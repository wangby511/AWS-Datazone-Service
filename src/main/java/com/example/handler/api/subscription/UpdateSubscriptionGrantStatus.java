package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateSubscriptionGrantStatusRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Environment;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;

public class UpdateSubscriptionGrantStatus implements RouteHandler {

    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateSubscriptionGrantStatus(DynamoDbTable<SubscriptionGrant> grantTable, ObjectMapper mapper) {
        this(grantTable, null, null, null, mapper);
    }

    public UpdateSubscriptionGrantStatus(
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.grantTable = grantTable;
        this.environmentTable = environmentTable;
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
            String assetIdentifier = (pathParams != null) ? pathParams.get("assetIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()
                    || assetIdentifier == null || assetIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.SUBSCRIPTION_GRANT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription grant identifier format.", mapper);
            }
            if (!assetIdentifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid assetIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateSubscriptionGrantStatusRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateSubscriptionGrantStatusRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getStatus() == null || reqBody.getStatus().isBlank()) {
                return ResponseUtils.validationError("Missing status.", mapper);
            }
            SubscriptionGrantStatus newStatus;
            try {
                newStatus = SubscriptionGrantStatus.valueOf(reqBody.getStatus());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid SubscriptionGrantStatus: " + reqBody.getStatus(), mapper);
            }

            SubscriptionGrant grant = grantTable.getItem(Key.builder().partitionValue(identifier).build());
            if (grant == null || !domainIdentifier.equals(grant.getDomainId())) {
                return ResponseUtils.notFoundError("Subscription grant not found in this domain.", mapper);
            }

            if (environmentTable != null && grant.getEnvironmentId() != null) {
                Environment env = environmentTable.getItem(Key.builder().partitionValue(grant.getEnvironmentId()).build());
                if (env != null) {
                    String denied = AuthorizationUtils.checkProjectPermission(
                            request, domainIdentifier, env.getProjectId(),
                            AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
                    if (denied != null) {
                        return ResponseUtils.accessDeniedError(denied, mapper);
                    }
                }
            }

            String now = Instant.now().toString();
            boolean assetFound = false;
            if (grant.getAssets() != null) {
                for (SubscribedAsset asset : grant.getAssets()) {
                    if (assetIdentifier.equals(asset.getAssetId())) {
                        assetFound = true;
                        asset.setStatus(newStatus);
                        if (reqBody.getTargetName() != null) {
                            asset.setTargetName(reqBody.getTargetName());
                        }
                        if (newStatus == SubscriptionGrantStatus.GRANTED) {
                            asset.setGrantedTimestamp(now);
                            asset.setFailureCause(null);
                            asset.setFailureTimestamp(null);
                        } else if (newStatus == SubscriptionGrantStatus.GRANT_FAILED
                                || newStatus == SubscriptionGrantStatus.REVOKE_FAILED) {
                            asset.setFailureTimestamp(now);
                            asset.setFailureCause(reqBody.getFailureCause());
                        }
                        break;
                    }
                }
            }

            if (!assetFound) {
                return ResponseUtils.notFoundError("Asset not found in this subscription grant.", mapper);
            }

            grant.setStatus(computeOverallStatus(grant.getAssets()));
            grant.setUpdatedAt(now);
            grant.setUpdatedBy(CallerContextUtils.resolveCallerId(request));

            grantTable.putItem(grant);

            return ResponseUtils.json(200, grant, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating subscription grant status: " + e.getMessage(), mapper);
        }
    }

    static SubscriptionGrantOverallStatus computeOverallStatus(List<SubscribedAsset> assets) {
        if (assets == null || assets.isEmpty()) {
            return SubscriptionGrantOverallStatus.COMPLETED;
        }
        boolean hasGrantFailed = false;
        boolean hasRevokeFailed = false;
        boolean hasInProgress = false;
        boolean hasPending = false;

        for (SubscribedAsset a : assets) {
            if (a.getStatus() == SubscriptionGrantStatus.GRANT_FAILED) {
                hasGrantFailed = true;
            } else if (a.getStatus() == SubscriptionGrantStatus.REVOKE_FAILED) {
                hasRevokeFailed = true;
            } else if (a.getStatus() == SubscriptionGrantStatus.GRANT_IN_PROGRESS
                    || a.getStatus() == SubscriptionGrantStatus.REVOKE_IN_PROGRESS) {
                hasInProgress = true;
            } else if (a.getStatus() == SubscriptionGrantStatus.GRANT_PENDING
                    || a.getStatus() == SubscriptionGrantStatus.REVOKE_PENDING) {
                hasPending = true;
            }
        }

        if (hasGrantFailed && hasRevokeFailed) {
            return SubscriptionGrantOverallStatus.GRANT_AND_REVOKE_FAILED;
        }
        if (hasGrantFailed) {
            return SubscriptionGrantOverallStatus.GRANT_FAILED;
        }
        if (hasRevokeFailed) {
            return SubscriptionGrantOverallStatus.REVOKE_FAILED;
        }
        if (hasInProgress) {
            return SubscriptionGrantOverallStatus.IN_PROGRESS;
        }
        if (hasPending) {
            return SubscriptionGrantOverallStatus.PENDING;
        }
        return SubscriptionGrantOverallStatus.COMPLETED;
    }
}
