package com.example.handler.api.membership;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.ProjectMembershipRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.UserDesignation;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteProjectMembership implements RouteHandler {

    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteProjectMembership(
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.membershipTable = membershipTable;
        this.projectTable = projectTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String projectIdentifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || projectIdentifier == null || projectIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!projectIdentifier.matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid project identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            ProjectMembershipRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), ProjectMembershipRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getMember() == null) {
                return ResponseUtils.validationError("Missing member.", mapper);
            }
            String userId = reqBody.getMember().getUserIdentifier();
            String groupId = reqBody.getMember().getGroupIdentifier();
            boolean hasUser = userId != null && !userId.isBlank();
            boolean hasGroup = groupId != null && !groupId.isBlank();
            if (hasUser == hasGroup) {
                return ResponseUtils.validationError(
                        "member must specify exactly one of userIdentifier or groupIdentifier.", mapper);
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(projectIdentifier).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }

            // RBAC check: non-SYSTEM caller must be PROJECT_OWNER of this project
            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, projectIdentifier,
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            String memberKey;
            if (hasUser) {
                UserProfile profile = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, userId);
                String resolvedId = (profile != null) ? profile.getId() : userId.trim();
                memberKey = IdUtils.buildMemberKey(resolvedId, null);
            } else {
                memberKey = IdUtils.buildMemberKey(null, groupId);
            }

            Key key = Key.builder().partitionValue(projectIdentifier).sortValue(memberKey).build();
            ProjectMembership existing = membershipTable.getItem(key);
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Project membership not found.", mapper);
            }

            // Governance invariant: cannot remove the last PROJECT_OWNER from a project
            if (existing.getDesignation() == UserDesignation.PROJECT_OWNER
                    && countProjectOwners(projectIdentifier) <= 1) {
                return ResponseUtils.conflictError(
                        "Cannot remove the last PROJECT_OWNER from a project. Assign another PROJECT_OWNER first.",
                        mapper);
            }

            membershipTable.deleteItem(key);

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting project membership: " + e.getMessage(), mapper);
        }
    }

    private int countProjectOwners(String projectId) {
        int owners = 0;
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(projectId).build()))
                .build();
        for (var page : membershipTable.query(req)) {
            for (ProjectMembership m : page.items()) {
                if (m.getDesignation() == UserDesignation.PROJECT_OWNER) {
                    owners++;
                }
            }
        }
        return owners;
    }
}
