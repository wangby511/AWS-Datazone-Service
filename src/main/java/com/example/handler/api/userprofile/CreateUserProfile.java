package com.example.handler.api.userprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateUserProfileRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.StatusEnums.UserProfileType;
import com.example.model.StatusEnums.UserType;
import com.example.model.UserProfile;
import com.example.model.UserProfile.IamUserProfileDetails;
import com.example.model.UserProfile.SsoUserProfileDetails;
import com.example.model.UserProfile.UserProfileDetails;
import com.example.utils.AuthorizationUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.Map;

public class CreateUserProfile implements RouteHandler {

    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final ObjectMapper mapper;

    public CreateUserProfile(
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(userProfileTable, domainTable, null, mapper);
    }

    public CreateUserProfile(
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            ObjectMapper mapper) {
        this.userProfileTable = userProfileTable;
        this.domainTable = domainTable;
        this.domainUnitTable = domainUnitTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateUserProfileRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateUserProfileRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getUserIdentifier() == null || reqBody.getUserIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing userIdentifier.", mapper);
            }

            UserType userType;
            if (reqBody.getUserType() != null && !reqBody.getUserType().isBlank()) {
                try {
                    userType = UserType.valueOf(reqBody.getUserType());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid userType: " + reqBody.getUserType(), mapper);
                }
            } else {
                userType = reqBody.getUserIdentifier().startsWith("arn:aws")
                        ? UserType.IAM_ROLE
                        : UserType.SSO_USER;
            }

            // Cross-resource check 1: Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create user profile when domain status is " + domain.getStatus() + ".", mapper);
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

            // Uniqueness check: (domainId, userIdentifier) must be unique
            String userIdentifier = reqBody.getUserIdentifier().trim();
            UserProfile existing = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, userIdentifier);
            if (existing != null) {
                return ResponseUtils.conflictError(
                        "User profile already exists for userIdentifier '" + userIdentifier + "' in this domain.", mapper);
            }

            UserProfileType profileType = (userType == UserType.SSO_USER)
                    ? UserProfileType.SSO
                    : UserProfileType.IAM;

            UserProfileDetails details;
            if (profileType == UserProfileType.IAM) {
                details = UserProfileDetails.builder()
                        .iam(IamUserProfileDetails.builder()
                                .arn(userIdentifier)
                                .sessionName(reqBody.getSessionName())
                                .build())
                        .build();
            } else {
                details = UserProfileDetails.builder()
                        .sso(SsoUserProfileDetails.builder()
                                .username(userIdentifier)
                                .build())
                        .build();
            }

            String now = Instant.now().toString();
            UserProfile profile = UserProfile.builder()
                    .id(IdUtils.generateUserProfileId())
                    .domainId(domainIdentifier)
                    .type(profileType)
                    .status(UserProfileStatus.ASSIGNED)
                    .details(details)
                    .userKey(IdUtils.buildUserKey(domainIdentifier, userIdentifier))
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            userProfileTable.putItem(profile);

            return ResponseUtils.json(201, profile, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating user profile: " + e.getMessage(), mapper);
        }
    }
}
