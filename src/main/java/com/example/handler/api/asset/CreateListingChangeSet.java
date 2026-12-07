package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateListingChangeSetRequest;
import com.example.dto.CreateListingChangeSetResponse;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetListingDetails;
import com.example.model.DataProduct;
import com.example.model.Domain;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.ChangeAction;
import com.example.model.StatusEnums.ChangeEntityType;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class CreateListingChangeSet implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public CreateListingChangeSet(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, null, null, null, mapper);
    }

    public CreateListingChangeSet(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, membershipTable, userProfileTable, null, mapper);
    }

    public CreateListingChangeSet(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.assetTable = assetTable;
        this.domainTable = domainTable;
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

            CreateListingChangeSetRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateListingChangeSetRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getAction() == null || reqBody.getAction().isBlank()) {
                return ResponseUtils.validationError("Missing action (PUBLISH or UNPUBLISH).", mapper);
            }
            ChangeAction action;
            try {
                action = ChangeAction.valueOf(reqBody.getAction());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid action: must be PUBLISH or UNPUBLISH.", mapper);
            }

            if (reqBody.getEntityType() == null || reqBody.getEntityType().isBlank()) {
                return ResponseUtils.validationError("Missing entityType.", mapper);
            }
            ChangeEntityType entityType;
            try {
                entityType = ChangeEntityType.valueOf(reqBody.getEntityType());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid entityType: must be ASSET or DATA_PRODUCT.", mapper);
            }
            if (reqBody.getEntityIdentifier() == null || reqBody.getEntityIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing entityIdentifier.", mapper);
            }
            String idRegex = (entityType == ChangeEntityType.DATA_PRODUCT)
                    ? Constants.DATA_PRODUCT_ID_REGEX
                    : Constants.ASSET_ID_REGEX;
            if (!reqBody.getEntityIdentifier().matches(idRegex)) {
                return ResponseUtils.validationError("Invalid entityIdentifier format.", mapper);
            }
            if (reqBody.getEntityRevision() != null && !reqBody.getEntityRevision().isBlank()
                    && !reqBody.getEntityRevision().matches(Constants.POSITIVE_INTEGER_REGEX)) {
                return ResponseUtils.validationError("Invalid entityRevision format.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot modify listing when domain status is " + domain.getStatus() + ".", mapper);
            }

            if (entityType == ChangeEntityType.DATA_PRODUCT) {
                return handleDataProductListing(request, domainIdentifier, reqBody, action);
            }

            Asset latest = assetTable.getItem(Key.builder()
                    .partitionValue(reqBody.getEntityIdentifier())
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (latest == null || !domainIdentifier.equals(latest.getDomainId())) {
                return ResponseUtils.notFoundError("Asset not found in this domain.", mapper);
            }

            // RBAC check: caller must be PROJECT_OWNER or PROJECT_CONTRIBUTOR of asset's owning project
            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, latest.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getEntityRevision() != null && !reqBody.getEntityRevision().isBlank()) {
                Asset targetRev = assetTable.getItem(Key.builder()
                        .partitionValue(reqBody.getEntityIdentifier())
                        .sortValue(IdUtils.buildAssetRevisionKey(reqBody.getEntityRevision()))
                        .build());
                if (targetRev == null || !domainIdentifier.equals(targetRev.getDomainId())) {
                    return ResponseUtils.notFoundError("Specified asset revision not found.", mapper);
                }
            }

            AssetListingDetails existingListing = latest.getListing();
            AssetListingDetails updatedListing;

            if (action == ChangeAction.PUBLISH) {
                String listingId = (existingListing != null && existingListing.getListingId() != null)
                        ? existingListing.getListingId()
                        : IdUtils.generateListingId();
                String listingRevision = (existingListing != null && existingListing.getListingRevision() != null)
                        ? String.valueOf(Integer.parseInt(existingListing.getListingRevision()) + 1)
                        : "1";
                updatedListing = AssetListingDetails.builder()
                        .listingId(listingId)
                        .listingRevision(listingRevision)
                        .listingStatus(ListingStatus.ACTIVE)
                        .build();
            } else {
                if (existingListing == null || existingListing.getListingStatus() != ListingStatus.ACTIVE) {
                    return ResponseUtils.conflictError("Asset does not have an active listing to unpublish.", mapper);
                }
                updatedListing = AssetListingDetails.builder()
                        .listingId(existingListing.getListingId())
                        .listingRevision(existingListing.getListingRevision())
                        .listingStatus(ListingStatus.INACTIVE)
                        .build();
            }

            latest.setListing(updatedListing);
            latest.setListingId(updatedListing.getListingId());
            assetTable.putItem(latest);

            CreateListingChangeSetResponse resp = CreateListingChangeSetResponse.builder()
                    .listingId(updatedListing.getListingId())
                    .listingRevision(updatedListing.getListingRevision())
                    .status(updatedListing.getListingStatus())
                    .build();

            return ResponseUtils.json(200, resp, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error processing listing change set: " + e.getMessage(), mapper);
        }
    }

    private APIGatewayProxyResponseEvent handleDataProductListing(
            APIGatewayProxyRequestEvent request,
            String domainIdentifier,
            CreateListingChangeSetRequest reqBody,
            ChangeAction action) {
        if (dataProductTable == null) {
            return ResponseUtils.validationError("DataProduct listing is not enabled.", mapper);
        }
        DataProduct latest = dataProductTable.getItem(Key.builder()
                .partitionValue(reqBody.getEntityIdentifier())
                .sortValue(Constants.ASSET_REVISION_LATEST)
                .build());
        if (latest == null || !domainIdentifier.equals(latest.getDomainId())) {
            return ResponseUtils.notFoundError("Data product not found in this domain.", mapper);
        }

        String denied = AuthorizationUtils.checkProjectPermission(
                request, domainIdentifier, latest.getOwningProjectId(),
                AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
        if (denied != null) {
            return ResponseUtils.accessDeniedError(denied, mapper);
        }

        DataProduct publishTarget = latest;
        if (reqBody.getEntityRevision() != null && !reqBody.getEntityRevision().isBlank()) {
            DataProduct targetRev = dataProductTable.getItem(Key.builder()
                    .partitionValue(reqBody.getEntityIdentifier())
                    .sortValue(IdUtils.buildAssetRevisionKey(reqBody.getEntityRevision()))
                    .build());
            if (targetRev == null || !domainIdentifier.equals(targetRev.getDomainId())) {
                return ResponseUtils.notFoundError("Specified data product revision not found.", mapper);
            }
            publishTarget = targetRev;
        }

        AssetListingDetails existingListing = latest.getListing();
        AssetListingDetails updatedListing;
        if (action == ChangeAction.PUBLISH) {
            if (publishTarget.getItems() == null || publishTarget.getItems().isEmpty()) {
                return ResponseUtils.validationError(
                        "Cannot publish an empty data product. Add at least one asset item first.", mapper);
            }
            String listingId = (existingListing != null && existingListing.getListingId() != null)
                    ? existingListing.getListingId()
                    : IdUtils.generateListingId();
            String listingRevision = (existingListing != null && existingListing.getListingRevision() != null)
                    ? String.valueOf(Integer.parseInt(existingListing.getListingRevision()) + 1)
                    : "1";
            updatedListing = AssetListingDetails.builder()
                    .listingId(listingId)
                    .listingRevision(listingRevision)
                    .listingStatus(ListingStatus.ACTIVE)
                    .build();
        } else {
            if (existingListing == null || existingListing.getListingStatus() != ListingStatus.ACTIVE) {
                return ResponseUtils.conflictError("Data product does not have an active listing to unpublish.", mapper);
            }
            updatedListing = AssetListingDetails.builder()
                    .listingId(existingListing.getListingId())
                    .listingRevision(existingListing.getListingRevision())
                    .listingStatus(ListingStatus.INACTIVE)
                    .build();
        }

        latest.setListing(updatedListing);
        latest.setListingId(updatedListing.getListingId());
        dataProductTable.putItem(latest);

        CreateListingChangeSetResponse resp = CreateListingChangeSetResponse.builder()
                .listingId(updatedListing.getListingId())
                .listingRevision(updatedListing.getListingRevision())
                .status(updatedListing.getListingStatus())
                .build();
        return ResponseUtils.json(200, resp, mapper);
    }
}
