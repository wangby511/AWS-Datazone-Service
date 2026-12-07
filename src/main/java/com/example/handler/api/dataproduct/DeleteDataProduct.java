package com.example.handler.api.dataproduct;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataProduct;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteDataProduct implements RouteHandler {

    private final DynamoDbTable<DataProduct> dataProductTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteDataProduct(
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.dataProductTable = dataProductTable;
        this.subscriptionTable = subscriptionTable;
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
            if (!identifier.matches(Constants.DATA_PRODUCT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data product identifier format.", mapper);
            }

            DataProduct latest = dataProductTable.getItem(Key.builder()
                    .partitionValue(identifier)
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

            // Guard 1: cannot delete DataProduct while it has an ACTIVE published listing
            if (latest.getListing() != null && latest.getListing().getListingStatus() == ListingStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Data product cannot be deleted while it has an active published listing. Unpublish the listing first.",
                        mapper);
            }

            // Guard 2: cannot delete DataProduct while APPROVED subscriptions still exist for its listing
            String listingId = latest.getListingId();
            if (listingId == null && latest.getListing() != null) {
                listingId = latest.getListing().getListingId();
            }
            if (listingId != null && hasApprovedSubscription(listingId)) {
                return ResponseUtils.conflictError(
                        "Data product cannot be deleted while APPROVED subscriptions still exist. Revoke active subscriptions first.",
                        mapper);
            }

            QueryEnhancedRequest allRevs = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .build();
            for (var page : dataProductTable.query(allRevs)) {
                for (DataProduct item : page.items()) {
                    dataProductTable.deleteItem(Key.builder()
                            .partitionValue(item.getId())
                            .sortValue(item.getRevisionKey())
                            .build());
                }
            }

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting data product: " + e.getMessage(), mapper);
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
}
