package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateSubscriptionTargetRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.Map;

public class UpdateSubscriptionTarget implements RouteHandler {

    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateSubscriptionTarget(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(targetTable, domainTable, null, null, mapper);
    }

    public UpdateSubscriptionTarget(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.targetTable = targetTable;
        this.domainTable = domainTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String environmentIdentifier = CreateSubscriptionTarget.resolveEnvId(pathParams);
            String targetIdentifier = (pathParams != null) ? pathParams.get("targetIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || environmentIdentifier == null || environmentIdentifier.isBlank()
                    || targetIdentifier == null || targetIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!environmentIdentifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentIdentifier format.", mapper);
            }
            if (!targetIdentifier.matches(Constants.SUBSCRIPTION_TARGET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription target identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateSubscriptionTargetRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateSubscriptionTargetRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() != null && reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Subscription target name cannot be blank.", mapper);
            }
            if (reqBody.getManageAccessRole() != null
                    && !reqBody.getManageAccessRole().matches(Constants.IAM_ROLE_ARN_REGEX)) {
                return ResponseUtils.validationError("Invalid manageAccessRole format.", mapper);
            }

            SubscriptionGrantCreationMode mode = null;
            if (reqBody.getSubscriptionGrantCreationMode() != null && !reqBody.getSubscriptionGrantCreationMode().isBlank()) {
                try {
                    mode = SubscriptionGrantCreationMode.valueOf(reqBody.getSubscriptionGrantCreationMode());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid subscriptionGrantCreationMode.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update subscription target when domain status is " + domain.getStatus() + ".", mapper);
            }

            SubscriptionTarget existing = targetTable.getItem(Key.builder().partitionValue(targetIdentifier).build());
            if (existing == null
                    || !domainIdentifier.equals(existing.getDomainId())
                    || !environmentIdentifier.equals(existing.getEnvironmentId())) {
                return ResponseUtils.notFoundError("Subscription target not found in this environment.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getName() != null) {
                existing.setName(reqBody.getName());
            }
            if (reqBody.getProvider() != null) {
                existing.setProvider(reqBody.getProvider());
            }
            if (reqBody.getManageAccessRole() != null) {
                existing.setManageAccessRole(reqBody.getManageAccessRole());
            }
            if (reqBody.getApplicableAssetTypes() != null) {
                existing.setApplicableAssetTypes(reqBody.getApplicableAssetTypes());
            }
            if (reqBody.getAuthorizedPrincipals() != null) {
                existing.setAuthorizedPrincipals(reqBody.getAuthorizedPrincipals());
            }
            if (mode != null) {
                existing.setSubscriptionGrantCreationMode(mode);
            }
            if (reqBody.getSubscriptionTargetConfig() != null) {
                existing.setSubscriptionTargetConfig(reqBody.getSubscriptionTargetConfig());
            }
            existing.setUpdatedAt(Instant.now().toString());
            existing.setUpdatedBy("SYSTEM");

            targetTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating subscription target: " + e.getMessage(), mapper);
        }
    }
}
