package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateSubscriptionRequestInput;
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
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.SubscribedListing;
import com.example.model.SubscribedListing.SubscribedAssetListing;
import com.example.model.SubscribedListing.SubscribedListingItem;
import com.example.model.SubscribedListing.SubscribedProductListing;
import com.example.model.SubscribedPrincipal;
import com.example.model.SubscribedPrincipal.SubscribedProject;
import com.example.model.Subscription;
import com.example.model.SubscriptionRequest;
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

public class CreateSubscriptionRequest implements RouteHandler {

    private final DynamoDbTable<SubscriptionRequest> requestTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public CreateSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this(requestTable, subscriptionTable, assetTable, domainTable, projectTable, null, null, null, mapper);
    }

    public CreateSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(requestTable, subscriptionTable, assetTable, domainTable, projectTable,
                membershipTable, userProfileTable, null, mapper);
    }

    public CreateSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.requestTable = requestTable;
        this.subscriptionTable = subscriptionTable;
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
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateSubscriptionRequestInput reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateSubscriptionRequestInput.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getRequestReason() == null || reqBody.getRequestReason().isBlank()) {
                return ResponseUtils.validationError("Missing requestReason.", mapper);
            }
            if (reqBody.getSubscribedListings() == null || reqBody.getSubscribedListings().isEmpty()) {
                return ResponseUtils.validationError("subscribedListings must contain at least one listing.", mapper);
            }
            if (reqBody.getSubscribedPrincipals() == null || reqBody.getSubscribedPrincipals().isEmpty()) {
                return ResponseUtils.validationError("subscribedPrincipals must contain at least one principal.", mapper);
            }

            String listingId = reqBody.getSubscribedListings().get(0).getIdentifier();
            if (listingId == null || !listingId.matches(Constants.LISTING_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscribedListings[0].identifier format.", mapper);
            }

            var principalInput = reqBody.getSubscribedPrincipals().get(0);
            if (principalInput.getProject() == null
                    || principalInput.getProject().getIdentifier() == null
                    || !principalInput.getProject().getIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscribedPrincipals[0].project.identifier.", mapper);
            }
            String consumerProjectId = principalInput.getProject().getIdentifier();

            // Cross-resource check 1: Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create subscription request when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: Consumer Project exists in Domain & ACTIVE
            Project consumerProject = projectTable.getItem(Key.builder().partitionValue(consumerProjectId).build());
            if (consumerProject == null || !domainIdentifier.equals(consumerProject.getDomainId())) {
                return ResponseUtils.notFoundError("Consumer project not found in this domain.", mapper);
            }
            if (consumerProject.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create subscription request when consumer project status is " + consumerProject.getProjectStatus() + ".",
                        mapper);
            }

            // RBAC check: caller must be PROJECT_OWNER or PROJECT_CONTRIBUTOR of consumer project
            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, consumerProjectId,
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cross-resource check 3: Target Listing (Asset or DataProduct) exists in Domain & is ACTIVE
            Asset listedAsset = findAssetByListingId(listingId);
            DataProduct listedProduct = null;
            if (listedAsset == null || !domainIdentifier.equals(listedAsset.getDomainId()) || listedAsset.getListing() == null) {
                listedAsset = null;
                listedProduct = findDataProductByListingId(listingId);
                if (listedProduct == null || !domainIdentifier.equals(listedProduct.getDomainId()) || listedProduct.getListing() == null) {
                    return ResponseUtils.notFoundError("Listing not found in this domain.", mapper);
                }
            }

            ListingStatus listingStatus = (listedAsset != null)
                    ? listedAsset.getListing().getListingStatus()
                    : listedProduct.getListing().getListingStatus();
            if (listingStatus != ListingStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot subscribe to listing in status " + listingStatus + ".", mapper);
            }

            String ownerProjectId = (listedAsset != null)
                    ? listedAsset.getOwningProjectId()
                    : listedProduct.getOwningProjectId();

            // Cross-resource check 4: Prevent self-subscription (consumer project cannot subscribe to its own listing)
            if (consumerProjectId.equals(ownerProjectId)) {
                return ResponseUtils.conflictError(
                        "A project cannot subscribe to its own listing.", mapper);
            }

            // Cross-resource check 5: Prevent duplicate PENDING request for the same (consumerProject, listingId)
            if (hasPendingRequest(consumerProjectId, listingId)) {
                return ResponseUtils.conflictError(
                        "A PENDING subscription request already exists for this listing and project.", mapper);
            }

            // Cross-resource check 6: Prevent duplicate APPROVED subscription for the same (consumerProject, listingId)
            if (hasApprovedSubscription(listingId, consumerProjectId)) {
                return ResponseUtils.conflictError(
                        "Consumer project already has an APPROVED subscription for this listing.", mapper);
            }

            Project producerProject = projectTable.getItem(Key.builder().partitionValue(ownerProjectId).build());
            String producerProjectName = (producerProject != null) ? producerProject.getName() : null;

            SubscribedListing subscribedListing;
            if (listedAsset != null) {
                subscribedListing = SubscribedListing.builder()
                        .id(listingId)
                        .revision(listedAsset.getListing().getListingRevision())
                        .name(listedAsset.getName())
                        .description(listedAsset.getDescription())
                        .ownerProjectId(ownerProjectId)
                        .ownerProjectName(producerProjectName)
                        .item(SubscribedListingItem.builder()
                                .assetListing(SubscribedAssetListing.builder()
                                        .entityId(listedAsset.getId())
                                        .entityRevision(listedAsset.getRevision())
                                        .entityType(listedAsset.getTypeIdentifier())
                                        .build())
                                .build())
                        .build();
            } else {
                List<SubscribedAssetListing> packagedAssets = new java.util.ArrayList<>();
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
                        packagedAssets.add(SubscribedAssetListing.builder()
                                .entityId(dpi.getIdentifier())
                                .entityRevision(dpi.getRevision() != null ? dpi.getRevision()
                                        : (itemAsset != null ? itemAsset.getRevision() : null))
                                .entityType(itemAsset != null ? itemAsset.getTypeIdentifier() : null)
                                .build());
                    }
                }
                subscribedListing = SubscribedListing.builder()
                        .id(listingId)
                        .revision(listedProduct.getListing().getListingRevision())
                        .name(listedProduct.getName())
                        .description(listedProduct.getDescription())
                        .ownerProjectId(ownerProjectId)
                        .ownerProjectName(producerProjectName)
                        .item(SubscribedListingItem.builder()
                                .productListing(SubscribedProductListing.builder()
                                        .entityId(listedProduct.getId())
                                        .entityRevision(listedProduct.getRevision())
                                        .name(listedProduct.getName())
                                        .description(listedProduct.getDescription())
                                        .glossaryTerms(listedProduct.getGlossaryTerms())
                                        .assetListings(packagedAssets)
                                        .build())
                                .build())
                        .build();
            }

            SubscribedPrincipal subscribedPrincipal = SubscribedPrincipal.builder()
                    .project(SubscribedProject.builder()
                            .id(consumerProject.getId())
                            .name(consumerProject.getName())
                            .build())
                    .build();

            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            SubscriptionRequest subRequest = SubscriptionRequest.builder()
                    .id(IdUtils.generateSubscriptionRequestId())
                    .domainId(domainIdentifier)
                    .approverProjectId(ownerProjectId)
                    .requesterProjectId(consumerProjectId)
                    .primaryListingId(listingId)
                    .status(SubscriptionRequestStatus.PENDING)
                    .requestReason(reqBody.getRequestReason())
                    .subscribedListings(List.of(subscribedListing))
                    .subscribedPrincipals(List.of(subscribedPrincipal))
                    .createdAt(now)
                    .createdBy(caller)
                    .updatedAt(now)
                    .build();

            requestTable.putItem(subRequest);

            return ResponseUtils.json(201, subRequest, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating subscription request: " + e.getMessage(), mapper);
        }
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

    private boolean hasPendingRequest(String consumerProjectId, String listingId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(consumerProjectId).build()))
                .build();
        for (var page : requestTable.index(Constants.GSI_BY_REQUESTER_PROJECT).query(queryReq)) {
            for (SubscriptionRequest req : page.items()) {
                if (req.getStatus() == SubscriptionRequestStatus.PENDING
                        && listingId.equals(req.getPrimaryListingId())) {
                    return true;
                }
            }
        }
        return false;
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
}
