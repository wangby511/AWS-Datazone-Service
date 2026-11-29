package com.example.handler.api.domain;

import com.example.handler.api.RouteHandler;
import com.example.utils.PaginationUtils;
import com.example.model.Domain;
import com.example.model.PaginatedResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.model.ScanEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Map;
import java.util.List;

public class ListDomains implements RouteHandler {
    
    private static final int DEFAULT_MAX_RESULTS = 10;
    private static final int MIN_MAX_RESULTS = 1;
    private static final int MAX_MAX_RESULTS = 50;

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
            int maxNumber = DEFAULT_MAX_RESULTS;
            if (queryParams != null && queryParams.containsKey("maxResults")) {
                try { 
                    maxNumber = Integer.parseInt(queryParams.get("maxResults")); 
                } catch (NumberFormatException e) {
                    return new APIGatewayProxyResponseEvent()
                            .withStatusCode(400)
                            .withBody("Invalid maxResults parameter.");
                }
                if (maxNumber < MIN_MAX_RESULTS || maxNumber > MAX_MAX_RESULTS) {
                    return new APIGatewayProxyResponseEvent()
                            .withStatusCode(400)
                            .withBody("maxResults must be between 1 and 50.");
                }
            }

            ScanEnhancedRequest.Builder scanBuilder = ScanEnhancedRequest.builder().limit(maxNumber);
            
            if (nextToken != null && !nextToken.isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(nextToken);
                if (key == null || !key.containsKey("identifier")) {
                    return new APIGatewayProxyResponseEvent()
                            .withStatusCode(400)
                            .withBody("Invalid nextToken.");
                }
                scanBuilder.exclusiveStartKey(key);
            }

            var pageIterator = domainTable.scan(scanBuilder.build()).iterator();
            List<Domain> items = java.util.Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            PaginatedResult<Domain> result = new PaginatedResult<>(items, newNextToken);
            
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(200)
                    .withBody(mapper.writeValueAsString(result));
        } catch (Exception e) { 
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(500)
                    .withBody("Error listing domains: " + e.getMessage()); 
        }
    }
}
