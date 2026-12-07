package com.example.handler.api.assetfilter;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.AssetFilter;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetAssetFilter implements RouteHandler {

    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final ObjectMapper mapper;

    public GetAssetFilter(DynamoDbTable<AssetFilter> assetFilterTable, ObjectMapper mapper) {
        this.assetFilterTable = assetFilterTable;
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

            AssetFilter filter = assetFilterTable.getItem(Key.builder().partitionValue(identifier).build());
            if (filter == null
                    || !domainIdentifier.equals(filter.getDomainId())
                    || !assetIdentifier.equals(filter.getAssetId())) {
                return ResponseUtils.notFoundError("Asset filter not found for this asset in this domain.", mapper);
            }

            return ResponseUtils.json(200, filter, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving asset filter: " + e.getMessage(), mapper);
        }
    }
}
