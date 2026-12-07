package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateSubscriptionGrantRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.model.DataProduct.DataProductItem;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.AssetScope;
import com.example.model.SubscriptionGrant.GrantedEntity;
import com.example.model.SubscriptionGrant.ListingRevision;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public class CreateSubscriptionGrant implements RouteHandler {

    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public CreateSubscriptionGrant(
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Environment> environmentTable,
            ObjectMapper mapper) {
        this(grantTable, subscriptionTable, targetTable, assetTable, domainTable, environmentTable, null, null, null, mapper);
    }

    public CreateSubscriptionGrant(
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(grantTable, subscriptionTable, targetTable, assetTable, domainTable, environmentTable,
                membershipTable, userProfileTable, null, mapper);
    }

    public CreateSubscriptionGrant(
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.grantTable = grantTable;
        this.subscriptionTable = subscriptionTable;
        this.targetTable = targetTable;
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.environmentTable = environmentTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.dataProductTable = dataProductTable;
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

            CreateSubscriptionGrantRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateSubscriptionGrantRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getEnvironmentIdentifier() == null
                    || !reqBody.getEnvironmentIdentifier().matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Missing or invalid environmentIdentifier.", mapper);
            }
            if (reqBody.getGrantedEntity() == null
                    || reqBody.getGrantedEntity().getListing() == null
                    || reqBody.getGrantedEntity().getListing().getIdentifier() == null
                    || !reqBody.getGrantedEntity().getListing().getIdentifier().matches(Constants.LISTING_ID_REGEX)) {
                return ResponseUtils.validationError("Missing or invalid grantedEntity.listing.identifier.", mapper);
            }
            if (reqBody.getSubscriptionTargetIdentifier() != null
                    && !reqBody.getSubscriptionTargetIdentifier().isBlank()
                    && !reqBody.getSubscriptionTargetIdentifier().matches(Constants.SUBSCRIPTION_TARGET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscriptionTargetIdentifier format.", mapper);
            }

            // Cross-resource check 1: Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create subscription grant when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: Consumer Environment exists in Domain & ACTIVE
            Environment env = environmentTable.getItem(Key.builder().partitionValue(reqBody.getEnvironmentIdentifier()).build());
            if (env == null || !domainIdentifier.equals(env.getDomainId())) {
                return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
            }
            if (env.getStatus() != EnvironmentStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create subscription grant when environment status is " + env.getStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, env.getProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cross-resource check 3: Optional SubscriptionTarget belongs to Domain & Environment
            SubscriptionTarget target = null;
            if (reqBody.getSubscriptionTargetIdentifier() != null && !reqBody.getSubscriptionTargetIdentifier().isBlank()) {
                target = targetTable.getItem(Key.builder().partitionValue(reqBody.getSubscriptionTargetIdentifier()).build());
                if (target == null
                        || !domainIdentifier.equals(target.getDomainId())
                        || !env.getId().equals(target.getEnvironmentId())) {
                    return ResponseUtils.notFoundError("Subscription target not found in this environment.", mapper);
                }
            }

            // Cross-resource check 4: Listing (Asset or DataProduct) exists & Consumer Project holds an APPROVED Subscription
            String listingId = reqBody.getGrantedEntity().getListing().getIdentifier();
            Asset listedAsset = findAssetByListingId(listingId);
            DataProduct listedProduct = null;
            List<Asset> grantableAssets = new java.util.ArrayList<>();
            String defaultListingRevision;

            if (listedAsset != null && domainIdentifier.equals(listedAsset.getDomainId()) && listedAsset.getListing() != null) {
                grantableAssets.add(listedAsset);
                defaultListingRevision = listedAsset.getListing().getListingRevision();
            } else {
                listedProduct = findDataProductByListingId(listingId);
                if (listedProduct == null || !domainIdentifier.equals(listedProduct.getDomainId()) || listedProduct.getListing() == null) {
                    return ResponseUtils.notFoundError("Listing not found in this domain.", mapper);
                }
                defaultListingRevision = listedProduct.getListing().getListingRevision();
                if (listedProduct.getItems() != null) {
                    for (DataProductItem dpi : listedProduct.getItems()) {
                        Asset itemAsset = null;
                        if (dpi.getRevision() != null && !dpi.getRevision().isBlank()) {
                            itemAsset = assetTable.getItem(Key.builder()
                                    .partitionValue(dpi.getIdentifier())
                                    .sortValue(IdUtils.buildAssetRevisionKey(dpi.getRevision()))
                                    .build());
                        }
                        if (itemAsset == null) {
                            itemAsset = assetTable.getItem(Key.builder()
                                    .partitionValue(dpi.getIdentifier())
                                    .sortValue(Constants.ASSET_REVISION_LATEST)
                                    .build());
                        }
                        if (itemAsset != null) {
                            grantableAssets.add(itemAsset);
                        }
                    }
                }
            }

            Subscription approvedSub = findApprovedSubscription(listingId, env.getProjectId());
            if (approvedSub == null) {
                return ResponseUtils.conflictError(
                        "No APPROVED subscription exists for this project and listing.", mapper);
            }

            List<Asset> applicableAssets = new java.util.ArrayList<>();
            for (Asset asset : grantableAssets) {
                if (target == null || isAssetTypeApplicable(target, asset.getTypeIdentifier())) {
                    applicableAssets.add(asset);
                }
            }
            if (applicableAssets.isEmpty()) {
                String typeDesc = !grantableAssets.isEmpty() ? grantableAssets.get(0).getTypeIdentifier() : "unknown";
                return ResponseUtils.conflictError(
                        "Subscription target does not support asset type '" + typeDesc + "'.", mapper);
            }

            String listingRevision = reqBody.getGrantedEntity().getListing().getRevision();
            if (listingRevision == null || listingRevision.isBlank()) {
                listingRevision = defaultListingRevision;
            }

            Map<String, String> targetNamesByAsset = new java.util.HashMap<>();
            if (reqBody.getAssetTargetNames() != null) {
                for (var mapping : reqBody.getAssetTargetNames()) {
                    if (mapping.getAssetId() != null) {
                        targetNamesByAsset.put(mapping.getAssetId(), mapping.getTargetName());
                    }
                }
            }

            String now = Instant.now().toString();
            boolean isManual = target != null
                    && target.getSubscriptionGrantCreationMode() == SubscriptionGrantCreationMode.MANUAL;

            SubscriptionGrantStatus assetStatus = isManual
                    ? SubscriptionGrantStatus.GRANT_PENDING
                    : SubscriptionGrantStatus.GRANTED;
            SubscriptionGrantOverallStatus overallStatus = isManual
                    ? SubscriptionGrantOverallStatus.PENDING
                    : SubscriptionGrantOverallStatus.COMPLETED;

            Map<String, AssetScope> acceptedScopesByAsset = new java.util.HashMap<>();
            if (approvedSub.getAcceptedAssetScopes() != null) {
                for (AssetScope scope : approvedSub.getAcceptedAssetScopes()) {
                    if (scope.getAssetId() != null) {
                        acceptedScopesByAsset.put(scope.getAssetId(), scope);
                    }
                }
            }

            List<SubscribedAsset> subscribedAssets = new java.util.ArrayList<>();
            for (Asset asset : applicableAssets) {
                subscribedAssets.add(SubscribedAsset.builder()
                        .assetId(asset.getId())
                        .assetRevision(asset.getRevision())
                        .status(assetStatus)
                        .targetName(targetNamesByAsset.get(asset.getId()))
                        .assetScope(acceptedScopesByAsset.get(asset.getId()))
                        .grantedTimestamp(isManual ? null : now)
                        .build());
            }

            String caller = CallerContextUtils.resolveCallerId(request);
            SubscriptionGrant grant = SubscriptionGrant.builder()
                    .id(IdUtils.generateSubscriptionGrantId())
                    .domainId(domainIdentifier)
                    .subscriptionId(approvedSub.getId())
                    .subscriptionTargetId(target != null ? target.getId() : null)
                    .environmentId(env.getId())
                    .subscribedListingId(listingId)
                    .status(overallStatus)
                    .grantedEntity(GrantedEntity.builder()
                            .listing(ListingRevision.builder()
                                    .id(listingId)
                                    .revision(listingRevision)
                                    .build())
                            .build())
                    .assets(subscribedAssets)
                    .createdAt(now)
                    .createdBy(caller)
                    .updatedAt(now)
                    .updatedBy(caller)
                    .build();

            grantTable.putItem(grant);

            return ResponseUtils.json(200, grant, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating subscription grant: " + e.getMessage(), mapper);
        }
    }

    static boolean isAssetTypeApplicable(SubscriptionTarget target, String assetType) {
        if (target.getApplicableAssetTypes() == null || target.getApplicableAssetTypes().isEmpty()) {
            return false;
        }
        return target.getApplicableAssetTypes().contains("*")
                || (assetType != null && target.getApplicableAssetTypes().contains(assetType));
    }

    private Asset findAssetByListingId(String listingId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(listingId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .limit(1)
                .build();
        var iter = assetTable.index(Constants.GSI_BY_LISTING_ID).query(queryReq).iterator();
        if (iter.hasNext()) {
            List<Asset> items = iter.next().items();
            if (!items.isEmpty()) {
                return items.get(0);
            }
        }
        return null;
    }

    private DataProduct findDataProductByListingId(String listingId) {
        if (dataProductTable == null) {
            return null;
        }
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(listingId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .limit(1)
                .build();
        var idx = dataProductTable.index(Constants.GSI_BY_LISTING_ID);
        if (idx == null) {
            return null;
        }
        var pages = idx.query(queryReq);
        if (pages == null) {
            return null;
        }
        var iter = pages.iterator();
        if (iter.hasNext()) {
            List<DataProduct> items = iter.next().items();
            if (!items.isEmpty()) {
                return items.get(0);
            }
        }
        return null;
    }

    private Subscription findApprovedSubscription(String listingId, String consumerProjectId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(listingId).build()))
                .build();
        for (var page : subscriptionTable.index(Constants.GSI_BY_LISTING).query(queryReq)) {
            for (Subscription sub : page.items()) {
                if (consumerProjectId.equals(sub.getOwningProjectId())
                        && sub.getStatus() == SubscriptionStatus.APPROVED) {
                    return sub;
                }
            }
        }
        return null;
    }
}
