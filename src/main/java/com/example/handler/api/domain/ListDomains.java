package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.PaginatedResult;
import com.example.model.StatusEnums.DomainStatus;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.model.ScanEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ListDomains implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public ListDomains(DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> queryParams = request.getQueryStringParameters();
            String nextToken = (queryParams != null) ? queryParams.get("nextToken") : null;
            String statusParam = (queryParams != null) ? queryParams.get("status") : null;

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

            ScanEnhancedRequest.Builder scanBuilder = ScanEnhancedRequest.builder().limit(maxNumber);

            if (statusParam != null && !statusParam.isBlank()) {
                DomainStatus statusFilter;
                try {
                    statusFilter = DomainStatus.valueOf(statusParam);
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid status filter: " + statusParam, mapper);
                }
                scanBuilder.filterExpression(Expression.builder()
                        .expression("#s = :statusVal")
                        .expressionNames(Map.of("#s", "status"))
                        .expressionValues(Map.of(":statusVal", AttributeValue.builder().s(statusFilter.name()).build()))
                        .build());
            }

            if (nextToken != null && !nextToken.isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(nextToken);
                if (key == null || !key.containsKey("id")) {
                    return ResponseUtils.validationError("Invalid nextToken.", mapper);
                }
                scanBuilder.exclusiveStartKey(key);
            }

            var pageIterator = domainTable.scan(scanBuilder.build()).iterator();
            List<Domain> items = Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            PaginatedResult<Domain> result = new PaginatedResult<>(items, newNextToken);
            return ResponseUtils.json(200, result, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing domains: " + e.getMessage(), mapper);
        }
    }
}
