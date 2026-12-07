package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.DecisionCommentRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.model.DataProduct.DataProductItem;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.SubscribedListing;
import com.example.model.SubscribedPrincipal;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.GrantedEntity;
import com.example.model.SubscriptionGrant.ListingRevision;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.SubscriptionRequest;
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

public class AcceptSubscriptionRequest implements RouteHandler {

    private final DynamoDbTable<SubscriptionRequest> requestTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public AcceptSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this(requestTable, subscriptionTable, targetTable, grantTable, assetTable,
                domainTable, projectTable, null, null, null, mapper);
    }

    public AcceptSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(requestTable, subscriptionTable, targetTable, grantTable, assetTable,
                domainTable, projectTable, membershipTable, userProfileTable, null, mapper);
    }

    public AcceptSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<SubscriptionGrant> grantTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.requestTable = requestTable;
        this.subscriptionTable = subscriptionTable;
        this.targetTable = targetTable;
        this.grantTable = grantTable;
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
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
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.SUBSCRIPTION_REQUEST_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription request identifier format.", mapper);
            }

            DecisionCommentRequest reqBody = new DecisionCommentRequest();
            if (request.getBody() != null && !request.getBody().isBlank()) {
                try {
                    reqBody = mapper.readValue(request.getBody(), DecisionCommentRequest.class);
                } catch (JsonProcessingException e) {
                    return ResponseUtils.validationError("Invalid JSON request body.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot accept subscription request when domain status is " + domain.getStatus() + ".", mapper);
            }

            SubscriptionRequest subReq = requestTable.getItem(Key.builder().partitionValue(identifier).build());
            if (subReq == null || !domainIdentifier.equals(subReq.getDomainId())) {
                return ResponseUtils.notFoundError("Subscription request not found in this domain.", mapper);
            }
            if (subReq.getStatus() != SubscriptionRequestStatus.PENDING) {
                return ResponseUtils.conflictError(
                        "Only PENDING subscription requests can be accepted (current status: " + subReq.getStatus() + ").",
                        mapper);
            }

            // RBAC check: caller must hold PROJECT_OWNER on the approver (producer) project
            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, subReq.getApproverProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Re-validate consumer project is still ACTIVE
            Project consumerProject = projectTable.getItem(Key.builder().partitionValue(subReq.getRequesterProjectId()).build());
            if (consumerProject == null || consumerProject.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError("Consumer project is no longer ACTIVE.", mapper);
            }

            // Re-validate target listing (Asset or DataProduct) is still ACTIVE
            SubscribedListing subscribedListing = subReq.getSubscribedListings().get(0);
            Asset listedAsset = findAssetByListingId(subscribedListing.getId());
            List<Asset> grantableAssets = new java.util.ArrayList<>();
            if (listedAsset != null
                    && listedAsset.getListing() != null
                    && listedAsset.getListing().getListingStatus() == ListingStatus.ACTIVE) {
                grantableAssets.add(listedAsset);
            } else {
                DataProduct listedProduct = findDataProductByListingId(subscribedListing.getId());
                if (listedProduct == null
                        || listedProduct.getListing() == null
                        || listedProduct.getListing().getListingStatus() != ListingStatus.ACTIVE) {
                    return ResponseUtils.conflictError("Subscribed listing is no longer ACTIVE.", mapper);
                }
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

            // Re-validate no duplicate APPROVED subscription exists for (consumerProject, listing)
            if (hasApprovedSubscription(subscribedListing.getId(), subReq.getRequesterProjectId())) {
                return ResponseUtils.conflictError(
                        "Consumer project already has an APPROVED subscription for this listing.", mapper);
            }

            String now = Instant.now().toString();
            SubscribedPrincipal principal = subReq.getSubscribedPrincipals().get(0);

            // Provision the approved Subscription
            String subscriptionId = IdUtils.generateSubscriptionId();
            Subscription subscription = Subscription.builder()
                    .id(subscriptionId)
                    .domainId(domainIdentifier)
                    .subscriptionRequestId(subReq.getId())
                    .subscribedListingId(subscribedListing.getId())
                    .owningProjectId(subReq.getRequesterProjectId())
                    .approverProjectId(subReq.getApproverProjectId())
                    .status(SubscriptionStatus.APPROVED)
                    .retainPermissions(false)
                    .subscribedListing(subscribedListing)
                    .subscribedPrincipal(principal)
                    .createdAt(now)
                    .createdBy("SYSTEM")
                    .updatedAt(now)
                    .updatedBy("SYSTEM")
                    .build();

            subscriptionTable.putItem(subscription);

            // Auto-create SubscriptionGrants for consumer project's AUTOMATIC SubscriptionTargets whose applicableAssetTypes match
            autoCreateGrants(domainIdentifier, subscriptionId, subReq.getRequesterProjectId(),
                    subscribedListing, grantableAssets, now);

            String caller = CallerContextUtils.resolveCallerId(request);
            // Transition SubscriptionRequest to ACCEPTED and link the created Subscription
            subReq.setStatus(SubscriptionRequestStatus.ACCEPTED);
            subReq.setDecisionComment(reqBody.getDecisionComment());
            subReq.setReviewerId(caller);
            subReq.setExistingSubscriptionId(subscriptionId);
            subReq.setUpdatedAt(now);
            subReq.setUpdatedBy(caller);

            requestTable.putItem(subReq);

            return ResponseUtils.json(200, subReq, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error accepting subscription request: " + e.getMessage(), mapper);
        }
    }

    private void autoCreateGrants(
            String domainId,
            String subscriptionId,
            String consumerProjectId,
            SubscribedListing subscribedListing,
            List<Asset> grantableAssets,
            String now) {
        QueryEnhancedRequest byProject = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(consumerProjectId).build()))
                .build();
        for (var page : targetTable.index(Constants.GSI_BY_PROJECT).query(byProject)) {
            for (SubscriptionTarget target : page.items()) {
                if (!domainId.equals(target.getDomainId())
                        || target.getSubscriptionGrantCreationMode() != SubscriptionGrantCreationMode.AUTOMATIC) {
                    continue;
                }
                List<SubscribedAsset> matchedAssets = new java.util.ArrayList<>();
                for (Asset asset : grantableAssets) {
                    if (CreateSubscriptionGrant.isAssetTypeApplicable(target, asset.getTypeIdentifier())) {
                        matchedAssets.add(SubscribedAsset.builder()
                                .assetId(asset.getId())
                                .assetRevision(asset.getRevision())
                                .status(SubscriptionGrantStatus.GRANTED)
                                .grantedTimestamp(now)
                                .build());
                    }
                }
                if (!matchedAssets.isEmpty()) {
                    SubscriptionGrant grant = SubscriptionGrant.builder()
                            .id(IdUtils.generateSubscriptionGrantId())
                            .domainId(domainId)
                            .subscriptionId(subscriptionId)
                            .subscriptionTargetId(target.getId())
                            .environmentId(target.getEnvironmentId())
                            .subscribedListingId(subscribedListing.getId())
                            .status(SubscriptionGrantOverallStatus.COMPLETED)
                            .grantedEntity(GrantedEntity.builder()
                                    .listing(ListingRevision.builder()
                                            .id(subscribedListing.getId())
                                            .revision(subscribedListing.getRevision())
                                            .build())
                                    .build())
                            .assets(matchedAssets)
                            .createdAt(now)
                            .createdBy("SYSTEM")
                            .updatedAt(now)
                            .updatedBy("SYSTEM")
                            .build();

                    grantTable.putItem(grant);
                }
            }
        }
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

    private boolean hasApprovedSubscription(String listingId, String consumerProjectId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(listingId).build()))
                .build();
        for (var page : subscriptionTable.index(Constants.GSI_BY_LISTING).query(queryReq)) {
            for (Subscription sub : page.items()) {
                if (consumerProjectId.equals(sub.getOwningProjectId())
                        && sub.getStatus() == SubscriptionStatus.APPROVED) {
                    return true;
                }
            }
        }
        return false;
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
}
