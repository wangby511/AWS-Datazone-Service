package com.example.handler.api.environment;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.PaginatedResult;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ListEnvironments implements RouteHandler {

    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public ListEnvironments(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this.environmentTable = environmentTable;
        this.domainTable = domainTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            Map<String, String> queryParams = request.getQueryStringParameters();

            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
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
                            Key.builder().partitionValue(domainIdentifier).build()
                    ))
                    .limit(maxNumber);

            List<String> conditions = new ArrayList<>();
            Map<String, String> exprNames = new HashMap<>();
            Map<String, AttributeValue> exprValues = new HashMap<>();

            if (queryParams != null) {
                addEqualsFilter(queryParams.get("projectIdentifier"), "projectId", "#projId", ":projId", conditions, exprNames, exprValues);
                addEqualsFilter(queryParams.get("environmentProfileIdentifier"), "environmentProfileId", "#profId", ":profId", conditions, exprNames, exprValues);
                addEqualsFilter(queryParams.get("environmentBlueprintIdentifier"), "environmentBlueprintId", "#bpId", ":bpId", conditions, exprNames, exprValues);
                addEqualsFilter(queryParams.get("awsAccountId"), "awsAccountId", "#acctId", ":acctId", conditions, exprNames, exprValues);
                addEqualsFilter(queryParams.get("awsAccountRegion"), "awsAccountRegion", "#region", ":region", conditions, exprNames, exprValues);
                addEqualsFilter(queryParams.get("provider"), "provider", "#prov", ":prov", conditions, exprNames, exprValues);

                String statusParam = queryParams.get("status");
                if (statusParam != null && !statusParam.isBlank()) {
                    EnvironmentStatus statusFilter;
                    try {
                        statusFilter = EnvironmentStatus.valueOf(statusParam);
                    } catch (IllegalArgumentException e) {
                        return ResponseUtils.validationError("Invalid status filter: " + statusParam, mapper);
                    }
                    addEqualsFilter(statusFilter.name(), "status", "#st", ":st", conditions, exprNames, exprValues);
                }

                String nameFilter = queryParams.get("name");
                if (nameFilter != null && !nameFilter.isBlank()) {
                    conditions.add("contains(#n, :nameVal)");
                    exprNames.put("#n", "name");
                    exprValues.put(":nameVal", AttributeValue.builder().s(nameFilter).build());
                }

                String nextToken = queryParams.get("nextToken");
                if (nextToken != null && !nextToken.isEmpty()) {
                    Map<String, AttributeValue> key = PaginationUtils.decodeToken(nextToken);
                    if (key == null
                            || !key.containsKey("id")
                            || !key.containsKey("domainId")
                            || !domainIdentifier.equals(key.get("domainId").s())) {
                        return ResponseUtils.validationError("Invalid nextToken.", mapper);
                    }
                    queryBuilder.exclusiveStartKey(key);
                }
            }

            if (!conditions.isEmpty()) {
                queryBuilder.filterExpression(Expression.builder()
                        .expression(String.join(" AND ", conditions))
                        .expressionNames(exprNames)
                        .expressionValues(exprValues)
                        .build());
            }

            var pageIterator = environmentTable.index(Constants.GSI_BY_DOMAIN).query(queryBuilder.build()).iterator();
            List<Environment> items = Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            return ResponseUtils.json(200, new PaginatedResult<>(items, newNextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing environments: " + e.getMessage(), mapper);
        }
    }

    private void addEqualsFilter(
            String value,
            String attrName,
            String namePlaceholder,
            String valuePlaceholder,
            List<String> conditions,
            Map<String, String> exprNames,
            Map<String, AttributeValue> exprValues) {
        if (value != null && !value.isBlank()) {
            conditions.add(namePlaceholder + " = " + valuePlaceholder);
            exprNames.put(namePlaceholder, attrName);
            exprValues.put(valuePlaceholder, AttributeValue.builder().s(value).build());
        }
    }
}
