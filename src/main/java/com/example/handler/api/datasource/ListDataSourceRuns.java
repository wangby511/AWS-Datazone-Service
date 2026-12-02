package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.PaginatedResult;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ListDataSourceRuns implements RouteHandler {

    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final ObjectMapper mapper;

    public ListDataSourceRuns(
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<DataSource> dataSourceTable,
            ObjectMapper mapper) {
        this.dataSourceRunTable = dataSourceRunTable;
        this.dataSourceTable = dataSourceTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            Map<String, String> queryParams = request.getQueryStringParameters();

            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String dataSourceIdentifier = null;
            if (pathParams != null) {
                dataSourceIdentifier = pathParams.get("dataSourceIdentifier");
                if (dataSourceIdentifier == null) {
                    dataSourceIdentifier = pathParams.get("identifier");
                }
            }

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || dataSourceIdentifier == null || dataSourceIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!dataSourceIdentifier.matches(Constants.DATA_SOURCE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid dataSourceIdentifier format.", mapper);
            }

            DataSource dataSource = dataSourceTable.getItem(Key.builder().partitionValue(dataSourceIdentifier).build());
            if (dataSource == null || !domainIdentifier.equals(dataSource.getDomainId())) {
                return ResponseUtils.notFoundError("Data source not found in this domain.", mapper);
            }

            int maxNumber = Constants.DEFAULT_MAX_RESULTS;
            if (queryParams != null && queryParams.containsKey("maxResults")) {
                try {
                    maxNumber = Integer.parseInt(queryParams.get("maxResults"));
                } catch (NumberFormatException e) {
                    return ResponseUtils.validationError("Invalid maxResults parameter.", mapper);
                }
                if (maxNumber < Constants.MIN_MAX_RESULTS || maxNumber > Constants.MAX_MAX_RESULTS) {
                    return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                }
            }

            QueryEnhancedRequest.Builder queryBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(
                            Key.builder().partitionValue(dataSourceIdentifier).build()
                    ))
                    .limit(maxNumber);

            if (queryParams != null) {
                String statusParam = queryParams.get("status");
                if (statusParam != null && !statusParam.isBlank()) {
                    DataSourceRunStatus statusFilter;
                    try {
                        statusFilter = DataSourceRunStatus.valueOf(statusParam);
                    } catch (IllegalArgumentException e) {
                        return ResponseUtils.validationError("Invalid status filter: " + statusParam, mapper);
                    }
                    queryBuilder.filterExpression(Expression.builder()
                            .expression("#s = :st")
                            .expressionNames(Map.of("#s", "status"))
                            .expressionValues(Map.of(":st", AttributeValue.builder().s(statusFilter.name()).build()))
                            .build());
                }

                String nextToken = queryParams.get("nextToken");
                if (nextToken != null && !nextToken.isEmpty()) {
                    Map<String, AttributeValue> key = PaginationUtils.decodeToken(nextToken);
                    if (key == null
                            || !key.containsKey("id")
                            || !key.containsKey("dataSourceId")
                            || !dataSourceIdentifier.equals(key.get("dataSourceId").s())) {
                        return ResponseUtils.validationError("Invalid nextToken.", mapper);
                    }
                    queryBuilder.exclusiveStartKey(key);
                }
            }

            var pageIterator = dataSourceRunTable.index(Constants.GSI_BY_DATA_SOURCE).query(queryBuilder.build()).iterator();
            List<DataSourceRun> items = Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            return ResponseUtils.json(200, new PaginatedResult<>(items, newNextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing data source runs: " + e.getMessage(), mapper);
        }
    }
}
