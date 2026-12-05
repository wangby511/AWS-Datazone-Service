package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteSubscriptionTarget implements RouteHandler {

    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteSubscriptionTarget(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            ObjectMapper mapper) {
        this(targetTable, grantTable, null, null, mapper);
    }

    public DeleteSubscriptionTarget(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.targetTable = targetTable;
        this.grantTable = grantTable;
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

            // Cannot delete SubscriptionTarget while active (non-REVOKED) SubscriptionGrants still exist
            if (hasActiveGrants(targetIdentifier)) {
                return ResponseUtils.conflictError(
                        "Subscription target cannot be deleted while active subscription grants exist. Revoke or delete active grants first.",
                        mapper);
            }

            targetTable.deleteItem(Key.builder().partitionValue(targetIdentifier).build());

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting subscription target: " + e.getMessage(), mapper);
        }
    }

    private boolean hasActiveGrants(String targetId) {
        QueryEnhancedRequest byTarget = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(targetId).build()))
                .build();
        for (var page : grantTable.index(Constants.GSI_BY_TARGET).query(byTarget)) {
            for (SubscriptionGrant grant : page.items()) {
                if (grant.getAssets() != null) {
                    for (SubscribedAsset asset : grant.getAssets()) {
                        if (asset.getStatus() != SubscriptionGrantStatus.REVOKED) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }
}
