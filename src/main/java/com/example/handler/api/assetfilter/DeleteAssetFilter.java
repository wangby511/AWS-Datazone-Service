package com.example.handler.api.assetfilter;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteAssetFilter implements RouteHandler {

    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteAssetFilter(
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.assetFilterTable = assetFilterTable;
        this.assetTable = assetTable;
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
            String assetIdentifier = (pathParams != null) ? pathParams.get("assetIdentifier") : null;
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || assetIdentifier == null || assetIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!assetIdentifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid assetIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.ASSET_FILTER_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid asset filter identifier format.", mapper);
            }

            AssetFilter existing = assetFilterTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null
                    || !domainIdentifier.equals(existing.getDomainId())
                    || !assetIdentifier.equals(existing.getAssetId())) {
                return ResponseUtils.notFoundError("Asset filter not found for this asset in this domain.", mapper);
            }

            Asset asset = assetTable.getItem(Key.builder()
                    .partitionValue(assetIdentifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (asset != null) {
                String denied = AuthorizationUtils.checkProjectPermission(
                        request, domainIdentifier, asset.getOwningProjectId(),
                        AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            // Guard: cannot delete an AssetFilter currently referenced by an active SubscriptionGrant
            if (grantTable != null && isReferencedByActiveGrant(domainIdentifier, identifier)) {
                return ResponseUtils.conflictError(
                        "Cannot delete asset filter '" + identifier
                                + "' because it is currently referenced by an active SubscriptionGrant.", mapper);
            }

            assetFilterTable.deleteItem(Key.builder().partitionValue(identifier).build());
            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting asset filter: " + e.getMessage(), mapper);
        }
    }

    private boolean isReferencedByActiveGrant(String domainId, String filterId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        for (var page : grantTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (SubscriptionGrant grant : page.items()) {
                if (grant.getAssets() == null) {
                    continue;
                }
                for (SubscribedAsset sa : grant.getAssets()) {
                    if (sa.getStatus() == SubscriptionGrantStatus.REVOKED) {
                        continue;
                    }
                    if (sa.getAssetScope() != null
                            && sa.getAssetScope().getFilterIds() != null
                            && sa.getAssetScope().getFilterIds().contains(filterId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
