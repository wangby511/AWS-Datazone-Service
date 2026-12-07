package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.DataProduct;
import com.example.model.DataProduct.DataProductItem;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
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

public class DeleteAsset implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final ObjectMapper mapper;

    public DeleteAsset(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            ObjectMapper mapper) {
        this(assetTable, subscriptionTable, null, null, null, null, null, mapper);
    }

    public DeleteAsset(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(assetTable, subscriptionTable, membershipTable, userProfileTable, null, null, null, mapper);
    }

    public DeleteAsset(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            ObjectMapper mapper) {
        this(assetTable, subscriptionTable, membershipTable, userProfileTable,
                dataProductTable, assetFilterTable, null, mapper);
    }

    public DeleteAsset(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            ObjectMapper mapper) {
        this.assetTable = assetTable;
        this.subscriptionTable = subscriptionTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.dataProductTable = dataProductTable;
        this.assetFilterTable = assetFilterTable;
        this.grantTable = grantTable;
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
            if (!identifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid asset identifier format.", mapper);
            }

            Asset latest = assetTable.getItem(Key.builder()
                    .partitionValue(identifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());

            if (latest == null || !domainIdentifier.equals(latest.getDomainId())) {
                return ResponseUtils.notFoundError("Asset not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, latest.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cannot delete an asset that currently has an ACTIVE published listing
            if (latest.getListing() != null && latest.getListing().getListingStatus() == ListingStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Asset cannot be deleted while it has an active published listing. Unpublish the listing first.",
                        mapper);
            }

            // Cannot delete an asset if APPROVED subscriptions still exist for its listing (even after unpublishing)
            String listingId = latest.getListingId();
            if (listingId == null && latest.getListing() != null) {
                listingId = latest.getListing().getListingId();
            }
            if (listingId != null && hasApprovedSubscription(listingId)) {
                return ResponseUtils.conflictError(
                        "Asset cannot be deleted while APPROVED subscriptions still exist. Revoke active subscriptions first.",
                        mapper);
            }

            // Cannot delete an asset that is currently packaged inside any DataProduct
            if (dataProductTable != null && isIncludedInAnyDataProduct(domainIdentifier, identifier)) {
                return ResponseUtils.conflictError(
                        "Asset cannot be deleted while it is included in one or more DataProducts. Remove it from DataProducts first.",
                        mapper);
            }

            // Collect attached AssetFilters and block deletion if any filter is still bound to an active SubscriptionGrant
            java.util.List<AssetFilter> attachedFilters = new java.util.ArrayList<>();
            if (assetFilterTable != null) {
                QueryEnhancedRequest byAsset = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                        .build();
                var idx = assetFilterTable.index(Constants.GSI_BY_ASSET);
                if (idx != null) {
                    var pages = idx.query(byAsset);
                    if (pages != null) {
                        for (var page : pages) {
                            for (AssetFilter filter : page.items()) {
                                if (domainIdentifier.equals(filter.getDomainId())) {
                                    attachedFilters.add(filter);
                                }
                            }
                        }
                    }
                }
            }
            if (grantTable != null && !attachedFilters.isEmpty()) {
                java.util.Set<String> filterIds = new java.util.HashSet<>();
                for (AssetFilter f : attachedFilters) {
                    filterIds.add(f.getId());
                }
                if (hasActiveGrantReferencingFilters(domainIdentifier, filterIds)) {
                    return ResponseUtils.conflictError(
                            "Asset cannot be deleted while its AssetFilters are still referenced by an active SubscriptionGrant.",
                            mapper);
                }
            }
            for (AssetFilter filter : attachedFilters) {
                assetFilterTable.deleteItem(Key.builder().partitionValue(filter.getId()).build());
            }

            // Delete LATEST and all immutable REV#* records for this asset ID
            QueryEnhancedRequest allRevisions = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .build();

            for (var page : assetTable.query(allRevisions)) {
                for (Asset item : page.items()) {
                    assetTable.deleteItem(Key.builder()
                            .partitionValue(item.getId())
                            .sortValue(item.getRevisionKey())
                            .build());
                }
            }

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting asset: " + e.getMessage(), mapper);
        }
    }

    private boolean hasApprovedSubscription(String listingId) {
        QueryEnhancedRequest byListing = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(listingId).build()))
                .build();
        for (var page : subscriptionTable.index(Constants.GSI_BY_LISTING).query(byListing)) {
            for (Subscription sub : page.items()) {
                if (sub.getStatus() == SubscriptionStatus.APPROVED) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isIncludedInAnyDataProduct(String domainId, String assetId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        var idx = dataProductTable.index(Constants.GSI_BY_DOMAIN);
        if (idx == null) {
            return false;
        }
        var pages = idx.query(req);
        if (pages == null) {
            return false;
        }
        for (var page : pages) {
            for (DataProduct dp : page.items()) {
                if (dp.getItems() != null) {
                    for (DataProductItem item : dp.getItems()) {
                        if (assetId.equals(item.getIdentifier())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean hasActiveGrantReferencingFilters(String domainId, java.util.Set<String> filterIds) {
        var idx = grantTable.index(Constants.GSI_BY_DOMAIN);
        if (idx == null) {
            return false;
        }
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        var pages = idx.query(req);
        if (pages == null) {
            return false;
        }
        for (var page : pages) {
            for (SubscriptionGrant grant : page.items()) {
                if (grant.getAssets() == null) {
                    continue;
                }
                for (SubscribedAsset sa : grant.getAssets()) {
                    if (sa.getStatus() == SubscriptionGrantStatus.REVOKED) {
                        continue;
                    }
                    if (sa.getAssetScope() != null && sa.getAssetScope().getFilterIds() != null) {
                        for (String fid : sa.getAssetScope().getFilterIds()) {
                            if (filterIds.contains(fid)) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }
}
