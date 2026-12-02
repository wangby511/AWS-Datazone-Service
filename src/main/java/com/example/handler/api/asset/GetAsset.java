package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetAsset implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final ObjectMapper mapper;

    public GetAsset(DynamoDbTable<Asset> assetTable, ObjectMapper mapper) {
        this.assetTable = assetTable;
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
            if (!identifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid asset identifier format.", mapper);
            }

            String revision = (queryParams != null) ? queryParams.get("revision") : null;
            String sortKey = Constants.ASSET_REVISION_LATEST;
            if (revision != null && !revision.isBlank()) {
                if (!revision.matches(Constants.POSITIVE_INTEGER_REGEX)) {
                    return ResponseUtils.validationError("Invalid revision parameter: must be a positive integer.", mapper);
                }
                sortKey = IdUtils.buildAssetRevisionKey(revision);
            }

            Asset asset = assetTable.getItem(Key.builder()
                    .partitionValue(identifier)
                    .sortValue(sortKey)
                    .build());

            if (asset == null || !domainIdentifier.equals(asset.getDomainId())) {
                return ResponseUtils.notFoundError("Asset not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, asset, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving asset: " + e.getMessage(), mapper);
        }
    }
}
