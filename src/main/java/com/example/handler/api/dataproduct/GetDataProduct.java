package com.example.handler.api.dataproduct;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataProduct;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetDataProduct implements RouteHandler {

    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public GetDataProduct(DynamoDbTable<DataProduct> dataProductTable, ObjectMapper mapper) {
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
            if (!identifier.matches(Constants.DATA_PRODUCT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data product identifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            String revision = (queryParams != null) ? queryParams.get("revision") : null;
            if (revision != null && !revision.isBlank() && !revision.matches(Constants.POSITIVE_INTEGER_REGEX)) {
                return ResponseUtils.validationError("Invalid revision format.", mapper);
            }

            String sortKey = (revision != null && !revision.isBlank())
                    ? IdUtils.buildAssetRevisionKey(revision)
                    : Constants.ASSET_REVISION_LATEST;

            DataProduct dp = dataProductTable.getItem(Key.builder()
                    .partitionValue(identifier)
                    .sortValue(sortKey)
                    .build());
            if (dp == null || !domainIdentifier.equals(dp.getDomainId())) {
                return ResponseUtils.notFoundError("Data product not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, dp, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving data product: " + e.getMessage(), mapper);
        }
    }
}
