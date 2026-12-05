package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.RevokeSubscriptionRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.time.Instant;
import java.util.Map;

public class RevokeSubscription implements RouteHandler {

    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public RevokeSubscription(
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            ObjectMapper mapper) {
        this(subscriptionTable, grantTable, null, null, mapper);
    }

    public RevokeSubscription(
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.subscriptionTable = subscriptionTable;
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
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.SUBSCRIPTION_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription identifier format.", mapper);
            }

            RevokeSubscriptionRequest reqBody = new RevokeSubscriptionRequest();
            if (request.getBody() != null && !request.getBody().isBlank()) {
                try {
                    reqBody = mapper.readValue(request.getBody(), RevokeSubscriptionRequest.class);
                } catch (JsonProcessingException e) {
                    return ResponseUtils.validationError("Invalid JSON request body.", mapper);
                }
            }

            Subscription existing = subscriptionTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Subscription not found in this domain.", mapper);
            }
            if (existing.getStatus() != SubscriptionStatus.APPROVED) {
                return ResponseUtils.conflictError(
                        "Cannot revoke subscription in status " + existing.getStatus() + ".", mapper);
            }

            // Approver (producer) project PROJECT_OWNER can revoke the subscription
            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getApproverProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            String now = Instant.now().toString();
            existing.setStatus(SubscriptionStatus.REVOKED);
            if (reqBody.getRetainPermissions() != null) {
                existing.setRetainPermissions(reqBody.getRetainPermissions());
            }
            existing.setUpdatedAt(now);
            existing.setUpdatedBy(CallerContextUtils.resolveCallerId(request));

            subscriptionTable.putItem(existing);

            // Unless retainPermissions=true, revoke all associated SubscriptionGrants
            if (!Boolean.TRUE.equals(existing.getRetainPermissions())) {
                revokeGrantsForSubscription(existing.getId(), now);
            }

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error revoking subscription: " + e.getMessage(), mapper);
        }
    }

    private void revokeGrantsForSubscription(String subscriptionId, String now) {
        QueryEnhancedRequest bySub = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(subscriptionId).build()))
                .build();
        for (var page : grantTable.index(Constants.GSI_BY_SUBSCRIPTION).query(bySub)) {
            for (SubscriptionGrant grant : page.items()) {
                if (grant.getAssets() != null) {
                    for (SubscribedAsset asset : grant.getAssets()) {
                        asset.setStatus(SubscriptionGrantStatus.REVOKED);
                    }
                }
                grant.setStatus(UpdateSubscriptionGrantStatus.computeOverallStatus(grant.getAssets()));
                grant.setUpdatedAt(now);
                grant.setUpdatedBy("SYSTEM");
                grantTable.putItem(grant);
            }
        }
    }
}
