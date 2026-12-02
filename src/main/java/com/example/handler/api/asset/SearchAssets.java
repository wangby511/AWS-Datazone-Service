package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.AssetItem;
import com.example.dto.SearchRequest;
import com.example.dto.SearchResponse;
import com.example.dto.SearchResultItem;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.Domain;
import com.example.model.StatusEnums.InventorySearchScope;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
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
import java.util.stream.Collectors;

public class SearchAssets implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public SearchAssets(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this.assetTable = assetTable;
        this.domainTable = domainTable;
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
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            SearchRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), SearchRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getSearchScope() == null || reqBody.getSearchScope().isBlank()) {
                return ResponseUtils.validationError("Missing searchScope.", mapper);
            }
            InventorySearchScope scope;
            try {
                scope = InventorySearchScope.valueOf(reqBody.getSearchScope());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid searchScope: " + reqBody.getSearchScope(), mapper);
            }

            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            if (reqBody.getMaxResults() != null) {
                maxResults = reqBody.getMaxResults();
                if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                    return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                }
            }

            if (reqBody.getOwningProjectIdentifier() != null && !reqBody.getOwningProjectIdentifier().isBlank()
                    && !reqBody.getOwningProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid owningProjectIdentifier format.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            // Non-ASSET scopes return an empty result cleanly until implemented
            if (scope != InventorySearchScope.ASSET) {
                return ResponseUtils.json(200, SearchResponse.builder()
                        .items(Collections.emptyList())
                        .totalMatchCount(0)
                        .build(), mapper);
            }

            boolean filterByProject = reqBody.getOwningProjectIdentifier() != null
                    && !reqBody.getOwningProjectIdentifier().isBlank();

            String indexName = filterByProject ? Constants.GSI_BY_PROJECT : Constants.GSI_BY_DOMAIN;
            String partitionVal = filterByProject ? reqBody.getOwningProjectIdentifier() : domainIdentifier;

            QueryEnhancedRequest.Builder queryBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue(partitionVal)
                            .sortValue(Constants.ASSET_REVISION_LATEST)
                            .build()))
                    .limit(maxResults);

            List<String> conditions = new ArrayList<>();
            Map<String, String> exprNames = new HashMap<>();
            Map<String, AttributeValue> exprValues = new HashMap<>();

            if (filterByProject) {
                conditions.add("#domId = :domId");
                exprNames.put("#domId", "domainId");
                exprValues.put(":domId", AttributeValue.builder().s(domainIdentifier).build());
            }

            if (reqBody.getSearchText() != null && !reqBody.getSearchText().isBlank()) {
                conditions.add("(contains(#n, :q) OR contains(#d, :q))");
                exprNames.put("#n", "name");
                exprNames.put("#d", "description");
                exprValues.put(":q", AttributeValue.builder().s(reqBody.getSearchText()).build());
            }

            if (!conditions.isEmpty()) {
                queryBuilder.filterExpression(Expression.builder()
                        .expression(String.join(" AND ", conditions))
                        .expressionNames(exprNames)
                        .expressionValues(exprValues)
                        .build());
            }

            if (reqBody.getNextToken() != null && !reqBody.getNextToken().isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(reqBody.getNextToken());
                String requiredPartitionAttr = filterByProject ? "owningProjectId" : "domainId";
                if (key == null
                        || !key.containsKey("id")
                        || !key.containsKey("revisionKey")
                        || !key.containsKey(requiredPartitionAttr)
                        || !partitionVal.equals(key.get(requiredPartitionAttr).s())) {
                    return ResponseUtils.validationError("Invalid nextToken.", mapper);
                }
                queryBuilder.exclusiveStartKey(key);
            }

            var pageIterator = assetTable.index(indexName).query(queryBuilder.build()).iterator();
            List<SearchResultItem> items = Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items().stream()
                        .map(asset -> SearchResultItem.builder().assetItem(AssetItem.fromAsset(asset)).build())
                        .collect(Collectors.toList());
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            SearchResponse response = SearchResponse.builder()
                    .items(items)
                    .nextToken(newNextToken)
                    .totalMatchCount(items.size())
                    .build();

            return ResponseUtils.json(200, response, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error searching assets: " + e.getMessage(), mapper);
        }
    }
}
