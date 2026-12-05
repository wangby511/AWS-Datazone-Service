package com.example.handler.api.environment;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSource;
import com.example.model.Environment;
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

public class DeleteEnvironment implements RouteHandler {

    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<SubscriptionTarget> subscriptionTargetTable;
    private final DynamoDbTable<SubscriptionGrant> subscriptionGrantTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            ObjectMapper mapper) {
        this(environmentTable, dataSourceTable, subscriptionTargetTable, subscriptionGrantTable, null, null, mapper);
    }

    public DeleteEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.environmentTable = environmentTable;
        this.dataSourceTable = dataSourceTable;
        this.subscriptionTargetTable = subscriptionTargetTable;
        this.subscriptionGrantTable = subscriptionGrantTable;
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
            if (!identifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environment identifier format.", mapper);
            }

            Environment environment = environmentTable.getItem(Key.builder().partitionValue(identifier).build());
            if (environment == null || !domainIdentifier.equals(environment.getDomainId())) {
                return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, environment.getProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            QueryEnhancedRequest byEnv = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .limit(1)
                    .build();

            // Cross-resource check 1: cannot delete Environment while DataSources still exist
            var dsIter = dataSourceTable.index(Constants.GSI_BY_ENVIRONMENT).query(byEnv).iterator();
            if (dsIter.hasNext() && !dsIter.next().items().isEmpty()) {
                return ResponseUtils.conflictError(
                        "Environment cannot be deleted while data sources still exist. Delete data sources first.", mapper);
            }

            // Cross-resource check 2: cannot delete Environment while SubscriptionTargets still exist
            var targetIter = subscriptionTargetTable.index(Constants.GSI_BY_ENVIRONMENT).query(byEnv).iterator();
            if (targetIter.hasNext() && !targetIter.next().items().isEmpty()) {
                return ResponseUtils.conflictError(
                        "Environment cannot be deleted while subscription targets still exist. Delete subscription targets first.",
                        mapper);
            }

            // Cross-resource check 3: cannot delete Environment while active (non-REVOKED) SubscriptionGrants exist
            if (hasActiveGrants(identifier)) {
                return ResponseUtils.conflictError(
                        "Environment cannot be deleted while active subscription grants exist. Revoke or delete active grants first.",
                        mapper);
            }

            environmentTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting environment: " + e.getMessage(), mapper);
        }
    }

    private boolean hasActiveGrants(String envId) {
        QueryEnhancedRequest allByEnv = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(envId).build()))
                .build();
        for (var page : subscriptionGrantTable.index(Constants.GSI_BY_ENVIRONMENT).query(allByEnv)) {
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
