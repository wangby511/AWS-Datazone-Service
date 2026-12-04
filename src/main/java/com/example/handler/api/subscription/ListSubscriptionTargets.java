package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Environment;
import com.example.model.PaginatedResult;
import com.example.model.SubscriptionTarget;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ListSubscriptionTargets implements RouteHandler {

    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final ObjectMapper mapper;

    public ListSubscriptionTargets(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Environment> environmentTable,
            ObjectMapper mapper) {
        this.targetTable = targetTable;
        this.environmentTable = environmentTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            Map<String, String> queryParams = request.getQueryStringParameters();

            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String environmentIdentifier = CreateSubscriptionTarget.resolveEnvId(pathParams);

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || environmentIdentifier == null || environmentIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!environmentIdentifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentIdentifier format.", mapper);
            }

            Environment env = environmentTable.getItem(Key.builder().partitionValue(environmentIdentifier).build());
            if (env == null || !domainIdentifier.equals(env.getDomainId())) {
                return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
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
                            Key.builder().partitionValue(environmentIdentifier).build()))
                    .limit(maxNumber);

            if (queryParams != null && queryParams.get("nextToken") != null && !queryParams.get("nextToken").isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(queryParams.get("nextToken"));
                if (key == null
                        || !key.containsKey("id")
                        || !key.containsKey("environmentId")
                        || !environmentIdentifier.equals(key.get("environmentId").s())) {
                    return ResponseUtils.validationError("Invalid nextToken.", mapper);
                }
                queryBuilder.exclusiveStartKey(key);
            }

            var iter = targetTable.index(Constants.GSI_BY_ENVIRONMENT).query(queryBuilder.build()).iterator();
            List<SubscriptionTarget> items = Collections.emptyList();
            String newNextToken = null;
            if (iter.hasNext()) {
                var page = iter.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            return ResponseUtils.json(200, new PaginatedResult<>(items, newNextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing subscription targets: " + e.getMessage(), mapper);
        }
    }
}
