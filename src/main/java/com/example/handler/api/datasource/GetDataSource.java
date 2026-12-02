package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSource;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetDataSource implements RouteHandler {

    private final DynamoDbTable<DataSource> dataSourceTable;
    private final ObjectMapper mapper;

    public GetDataSource(DynamoDbTable<DataSource> dataSourceTable, ObjectMapper mapper) {
        this.dataSourceTable = dataSourceTable;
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
            if (!identifier.matches(Constants.DATA_SOURCE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data source identifier format.", mapper);
            }

            DataSource dataSource = dataSourceTable.getItem(Key.builder().partitionValue(identifier).build());
            if (dataSource == null || !domainIdentifier.equals(dataSource.getDomainId())) {
                return ResponseUtils.notFoundError("Data source not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, dataSource, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving data source: " + e.getMessage(), mapper);
        }
    }
}
