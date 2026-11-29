package com.example.handler.api.project;

import com.example.handler.api.RouteHandler;
import com.example.utils.PaginationUtils;
import com.example.model.Project;
import com.example.model.PaginatedResult;
import com.example.constant.Constants;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Map;
import java.util.List;

public class ListProjects implements RouteHandler {
    
    private static final int DEFAULT_MAX_RESULTS = 10;
    private static final int MIN_MAX_RESULTS = 1;
    private static final int MAX_MAX_RESULTS = 50;

    private final DynamoDbTable<Project> projectTable; 
    private final ObjectMapper mapper;

    public ListProjects(DynamoDbTable<Project> projectTable, ObjectMapper mapper) { 
        this.projectTable = projectTable; 
        this.mapper = mapper; 
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> queryParams = request.getQueryStringParameters();
            Map<String, String> pathParams = request.getPathParameters();
            
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null) {
                return new APIGatewayProxyResponseEvent()
                        .withStatusCode(400)
                        .withBody("Missing domainIdentifier.");
            }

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

            QueryEnhancedRequest.Builder queryBuilder = QueryEnhancedRequest.builder()
                .queryConditional(software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional.keyEqualTo(
                    Key.builder().partitionValue(domainIdentifier).build()
                ))
                .limit(maxNumber);

            if (nextToken != null && !nextToken.isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(nextToken);
                if (key == null
                        || !key.containsKey("id")
                        || !key.containsKey("domainIdentifier")
                        || !domainIdentifier.equals(key.get("domainIdentifier").s())) {
                    return new APIGatewayProxyResponseEvent()
                            .withStatusCode(400)
                            .withBody("Invalid nextToken.");
                }
                queryBuilder.exclusiveStartKey(key);
            }

            var pageIterator = projectTable.index(Constants.GSI_BY_DOMAIN).query(queryBuilder.build()).iterator();
            List<Project> items = java.util.Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            PaginatedResult<Project> result = new PaginatedResult<>(items, newNextToken);
            
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(200)
                    .withBody(mapper.writeValueAsString(result));
        } catch (Exception e) { 
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(500)
                    .withBody("Error listing projects: " + e.getMessage()); 
        }
    }
}
