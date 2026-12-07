package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.ListingResponse;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.List;
import java.util.Map;

public class GetListing implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public GetListing(DynamoDbTable<Asset> assetTable, ObjectMapper mapper) {
        this(assetTable, null, mapper);
    }

    public GetListing(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.assetTable = assetTable;
        this.dataProductTable = dataProductTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            Map<String, String> queryParams = request.getQueryStringParameters();

            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.LISTING_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid listing identifier format.", mapper);
            }

            String requestedRevision = (queryParams != null) ? queryParams.get("listingRevision") : null;
            if (requestedRevision != null && !requestedRevision.isBlank()
                    && !requestedRevision.matches(Constants.POSITIVE_INTEGER_REGEX)) {
                return ResponseUtils.validationError("Invalid listingRevision parameter.", mapper);
            }

            QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue(identifier)
                            .sortValue(Constants.ASSET_REVISION_LATEST)
                            .build()))
                    .limit(1)
                    .build();

            Asset asset = null;
            var iter = assetTable.index(Constants.GSI_BY_LISTING_ID).query(queryReq).iterator();
            if (iter.hasNext()) {
                List<Asset> items = iter.next().items();
                if (!items.isEmpty()) {
                    asset = items.get(0);
                }
            }

            if (asset != null && domainIdentifier.equals(asset.getDomainId()) && asset.getListing() != null) {
                if (requestedRevision != null && !requestedRevision.isBlank()
                        && !requestedRevision.equals(asset.getListing().getListingRevision())) {
                    return ResponseUtils.notFoundError("Listing revision not found.", mapper);
                }
                return ResponseUtils.json(200, ListingResponse.fromAsset(asset), mapper);
            }

            if (dataProductTable != null) {
                var dpIndex = dataProductTable.index(Constants.GSI_BY_LISTING_ID);
                if (dpIndex != null) {
                    var dpPages = dpIndex.query(queryReq);
                    if (dpPages != null) {
                        var dpIter = dpPages.iterator();
                        if (dpIter.hasNext()) {
                            List<DataProduct> dpItems = dpIter.next().items();
                            if (!dpItems.isEmpty()) {
                                DataProduct dp = dpItems.get(0);
                                if (domainIdentifier.equals(dp.getDomainId()) && dp.getListing() != null) {
                                    if (requestedRevision != null && !requestedRevision.isBlank()
                                            && !requestedRevision.equals(dp.getListing().getListingRevision())) {
                                        return ResponseUtils.notFoundError("Listing revision not found.", mapper);
                                    }
                                    return ResponseUtils.json(200, ListingResponse.fromDataProduct(dp), mapper);
                                }
                            }
                        }
                    }
                }
            }

            return ResponseUtils.notFoundError("Listing not found in this domain.", mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving listing: " + e.getMessage(), mapper);
        }
    }
}
