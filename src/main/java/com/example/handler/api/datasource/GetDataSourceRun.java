package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSourceRun;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetDataSourceRun implements RouteHandler {

    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final ObjectMapper mapper;

    public GetDataSourceRun(DynamoDbTable<DataSourceRun> dataSourceRunTable, ObjectMapper mapper) {
        this.dataSourceRunTable = dataSourceRunTable;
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
            if (!identifier.matches(Constants.DATA_SOURCE_RUN_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data source run identifier format.", mapper);
            }

            DataSourceRun run = dataSourceRunTable.getItem(Key.builder().partitionValue(identifier).build());
            if (run == null || !domainIdentifier.equals(run.getDomainId())) {
                return ResponseUtils.notFoundError("Data source run not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, run, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving data source run: " + e.getMessage(), mapper);
        }
    }
}
