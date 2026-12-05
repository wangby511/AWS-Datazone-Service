package com.example.handler.api.domainunit;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.PaginatedResult;
import com.example.handler.api.RouteHandler;
import com.example.model.DomainUnit;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ListDomainUnitsForParent implements RouteHandler {

    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final ObjectMapper mapper;

    public ListDomainUnitsForParent(DynamoDbTable<DomainUnit> domainUnitTable, ObjectMapper mapper) {
        this.domainUnitTable = domainUnitTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            String parentId = (queryParams != null) ? queryParams.get("parentDomainUnitIdentifier") : null;
            if (parentId == null || !parentId.matches(Constants.DOMAIN_UNIT_ID_REGEX)) {
                return ResponseUtils.validationError("Missing or invalid parentDomainUnitIdentifier.", mapper);
            }

            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            Map<String, AttributeValue> exclusiveStartKey = null;
            if (queryParams.containsKey("maxResults") && queryParams.get("maxResults") != null) {
                try {
                    maxResults = Integer.parseInt(queryParams.get("maxResults"));
                    if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                        return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                    }
                } catch (NumberFormatException e) {
                    return ResponseUtils.validationError("Invalid maxResults parameter.", mapper);
                }
            }
            if (queryParams.containsKey("nextToken") && queryParams.get("nextToken") != null) {
                try {
                    exclusiveStartKey = PaginationUtils.decodeToken(queryParams.get("nextToken"));
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid nextToken format.", mapper);
                }
            }

            DomainUnit parent = domainUnitTable.getItem(Key.builder().partitionValue(parentId).build());
            if (parent == null || !domainIdentifier.equals(parent.getDomainId())) {
                return ResponseUtils.notFoundError("Parent domain unit not found in this domain.", mapper);
            }

            QueryEnhancedRequest.Builder qBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(parentId).build()))
                    .limit(maxResults);
            if (exclusiveStartKey != null) {
                qBuilder.exclusiveStartKey(exclusiveStartKey);
            }

            List<Map<String, String>> items = new ArrayList<>();
            String nextToken = null;
            var iter = domainUnitTable.index(Constants.GSI_BY_PARENT).query(qBuilder.build()).iterator();
            if (iter.hasNext()) {
                Page<DomainUnit> page = iter.next();
                for (DomainUnit unit : page.items()) {
                    if (!domainIdentifier.equals(unit.getDomainId())) {
                        continue;
                    }
                    Map<String, String> summary = new LinkedHashMap<>();
                    summary.put("id", unit.getId());
                    summary.put("name", unit.getName());
                    items.add(summary);
                }
                if (page.lastEvaluatedKey() != null && !page.lastEvaluatedKey().isEmpty()) {
                    nextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
                }
            }

            return ResponseUtils.json(200, new PaginatedResult<>(items, nextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing domain units: " + e.getMessage(), mapper);
        }
    }
}
