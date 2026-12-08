package com.example.handler.api.userprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateUserProfileRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.UserDesignation;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.StatusEnums.UserProfileType;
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

import java.time.Instant;
import java.util.Map;

public class UpdateUserProfile implements RouteHandler {

    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final ObjectMapper mapper;

    public UpdateUserProfile(
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(userProfileTable, domainTable, null, null, mapper);
    }

    public UpdateUserProfile(
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            ObjectMapper mapper) {
        this(userProfileTable, domainTable, membershipTable, null, mapper);
    }

    public UpdateUserProfile(
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            ObjectMapper mapper) {
        this.userProfileTable = userProfileTable;
        this.domainTable = domainTable;
        this.membershipTable = membershipTable;
        this.domainUnitTable = domainUnitTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String userIdentifier = (pathParams != null) ? pathParams.get("userIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || userIdentifier == null || userIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateUserProfileRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateUserProfileRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getStatus() == null || reqBody.getStatus().isBlank()) {
                return ResponseUtils.validationError("Missing status.", mapper);
            }
            UserProfileStatus newStatus;
            try {
                newStatus = UserProfileStatus.valueOf(reqBody.getStatus());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid status: " + reqBody.getStatus(), mapper);
            }

            UserProfileType expectedType = null;
            if (reqBody.getType() != null && !reqBody.getType().isBlank()) {
                try {
                    expectedType = UserProfileType.valueOf(reqBody.getType());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid type: " + reqBody.getType(), mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update user profile when domain status is " + domain.getStatus() + ".", mapper);
            }

            if (domainUnitTable != null && domain.getRootDomainUnitId() != null) {
                DomainUnit rootUnit = domainUnitTable.getItem(
                        Key.builder().partitionValue(domain.getRootDomainUnitId()).build());
                String denied = AuthorizationUtils.checkDomainUnitOwnerPermission(
                        request, domainIdentifier, rootUnit, domainUnitTable, userProfileTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            UserProfile existing = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, userIdentifier);
            if (existing == null || (expectedType != null && existing.getType() != expectedType)) {
                return ResponseUtils.notFoundError("User profile not found in this domain.", mapper);
            }

            // Governance invariant: cannot deactivate or unassign a user who is the last PROJECT_OWNER of a project
            if ((newStatus == UserProfileStatus.DEACTIVATED || newStatus == UserProfileStatus.NOT_ASSIGNED)
                    && membershipTable != null) {
                String soleOwnerProject = findProjectWhereSoleOwner(domainIdentifier, existing.getId());
                if (soleOwnerProject != null) {
                    return ResponseUtils.conflictError(
                            "Cannot set user profile status to " + newStatus
                                    + " while user is the last PROJECT_OWNER of project '" + soleOwnerProject + "'.",
                            mapper);
                }
            }

            existing.setStatus(newStatus);
            existing.setUpdatedAt(Instant.now().toString());
            userProfileTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating user profile: " + e.getMessage(), mapper);
        }
    }

    private String findProjectWhereSoleOwner(String domainId, String userProfileId) {
        String memberKey = IdUtils.buildMemberKey(userProfileId, null);
        QueryEnhancedRequest byMember = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(memberKey).build()))
                .build();
        for (var page : membershipTable.index(Constants.GSI_BY_MEMBER).query(byMember)) {
            for (ProjectMembership m : page.items()) {
                if (domainId.equals(m.getDomainId()) && m.getDesignation() == UserDesignation.PROJECT_OWNER) {
                    if (AuthorizationUtils.countProjectOwners(membershipTable, m.getProjectId()) <= 1) {
                        return m.getProjectId();
                    }
                }
            }
        }
        return null;
    }
}
