package com.example.handler.api.membership;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.ProjectMembershipRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.ProjectMembership.GroupDetails;
import com.example.model.ProjectMembership.MemberDetails;
import com.example.model.ProjectMembership.UserDetails;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.UserDesignation;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.Map;

public class CreateProjectMembership implements RouteHandler {

    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateProjectMembership(
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.membershipTable = membershipTable;
        this.projectTable = projectTable;
        this.domainTable = domainTable;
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

            if (reqBody.getDesignation() == null || reqBody.getDesignation().isBlank()) {
                return ResponseUtils.validationError("Missing designation.", mapper);
            }
            UserDesignation designation;
            try {
                designation = UserDesignation.valueOf(reqBody.getDesignation());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid designation: " + reqBody.getDesignation(), mapper);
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

            // Cross-resource check 1: Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot add project member when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: Project exists in Domain & ACTIVE
            Project project = projectTable.getItem(Key.builder().partitionValue(projectIdentifier).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot add project member when project status is " + project.getProjectStatus() + ".", mapper);
            }

            // RBAC check: if project already has an owner and caller is non-SYSTEM, caller must be PROJECT_OWNER
            if (!CallerContextUtils.isSystemCaller(request)
                    && AuthorizationUtils.hasAnyProjectOwner(membershipTable, projectIdentifier)) {
                String denied = AuthorizationUtils.checkProjectPermission(
                        request, domainIdentifier, projectIdentifier,
                        AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            // Cross-resource check 3: If member is a user, UserProfile must exist in this Domain & not DEACTIVATED
            String memberKey;
            MemberDetails memberDetails;
            if (hasUser) {
                UserProfile profile = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, userId);
                if (profile == null) {
                    return ResponseUtils.notFoundError("User profile not found in this domain.", mapper);
                }
                if (AuthorizationUtils.isProfileInactive(profile)) {
                    return ResponseUtils.conflictError(
                            "Cannot add a " + profile.getStatus() + " user profile to a project.", mapper);
                }
                memberKey = IdUtils.buildMemberKey(profile.getId(), null);
                memberDetails = MemberDetails.builder()
                        .user(UserDetails.builder().userId(profile.getId()).build())
                        .build();
            } else {
                memberKey = IdUtils.buildMemberKey(null, groupId);
                memberDetails = MemberDetails.builder()
                        .group(GroupDetails.builder().groupId(groupId.trim()).build())
                        .build();
            }

            ProjectMembership membership = ProjectMembership.builder()
                    .projectId(projectIdentifier)
                    .memberKey(memberKey)
                    .domainId(domainIdentifier)
                    .memberDetails(memberDetails)
                    .designation(designation)
                    .createdAt(Instant.now().toString())
                    .createdBy(CallerContextUtils.resolveCallerId(request))
                    .build();

            membershipTable.putItem(membership);

            return ResponseUtils.json(200, Map.of(), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating project membership: " + e.getMessage(), mapper);
        }
    }
}
