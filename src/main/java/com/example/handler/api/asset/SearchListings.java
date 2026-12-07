package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.SearchListingsRequest;
import com.example.dto.SearchListingsResponse;
import com.example.dto.SearchListingsResponse.SearchListingsResultItem;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.model.Domain;
import com.example.model.StatusEnums.ListingStatus;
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

public class SearchListings implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public SearchListings(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, null, mapper);
    }

    public SearchListings(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.dataProductTable = dataProductTable;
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

            SearchListingsRequest reqBody = new SearchListingsRequest();
            if (request.getBody() != null && !request.getBody().isBlank()) {
                try {
                    reqBody = mapper.readValue(request.getBody(), SearchListingsRequest.class);
                } catch (JsonProcessingException e) {
                    return ResponseUtils.validationError("Invalid JSON request body.", mapper);
                }
            }

            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            if (reqBody.getMaxResults() != null) {
                maxResults = reqBody.getMaxResults();
                if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                    return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            QueryEnhancedRequest.Builder queryBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue(domainIdentifier)
                            .sortValue(Constants.ASSET_REVISION_LATEST)
                            .build()))
                    .limit(maxResults);

            // Only return published ACTIVE listings visible in the Domain catalog
            List<String> conditions = new ArrayList<>();
            Map<String, String> exprNames = new HashMap<>();
            Map<String, AttributeValue> exprValues = new HashMap<>();

            conditions.add("#lst.#lstStatus = :activeStatus");
            exprNames.put("#lst", "listing");
            exprNames.put("#lstStatus", "listingStatus");
            exprValues.put(":activeStatus", AttributeValue.builder().s(ListingStatus.ACTIVE.name()).build());

            if (reqBody.getSearchText() != null && !reqBody.getSearchText().isBlank()) {
                conditions.add("(contains(#n, :q) OR contains(#d, :q))");
                exprNames.put("#n", "name");
                exprNames.put("#d", "description");
                exprValues.put(":q", AttributeValue.builder().s(reqBody.getSearchText()).build());
            }

            queryBuilder.filterExpression(Expression.builder()
                    .expression(String.join(" AND ", conditions))
                    .expressionNames(exprNames)
                    .expressionValues(exprValues)
                    .build());

            if (reqBody.getNextToken() != null && !reqBody.getNextToken().isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(reqBody.getNextToken());
                if (key == null
                        || !key.containsKey("id")
                        || !key.containsKey("revisionKey")
                        || !key.containsKey("domainId")
                        || !domainIdentifier.equals(key.get("domainId").s())) {
                    return ResponseUtils.validationError("Invalid nextToken.", mapper);
                }
                queryBuilder.exclusiveStartKey(key);
            }

            var pageIterator = assetTable.index(Constants.GSI_BY_DOMAIN).query(queryBuilder.build()).iterator();
            List<SearchListingsResultItem> items = new ArrayList<>();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items.addAll(page.items().stream()
                        .filter(a -> a.getListing() != null && a.getListing().getListingStatus() == ListingStatus.ACTIVE)
                        .map(SearchListingsResponse::fromAsset)
                        .collect(Collectors.toList()));
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            // Include published ACTIVE DataProduct listings on initial page when remaining capacity allows
            if (dataProductTable != null && reqBody.getNextToken() == null && items.size() < maxResults) {
                QueryEnhancedRequest dpQuery = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                .partitionValue(domainIdentifier)
                                .sortValue(Constants.ASSET_REVISION_LATEST)
                                .build()))
                        .build();
                String queryLower = (reqBody.getSearchText() != null) ? reqBody.getSearchText().trim().toLowerCase() : null;
                var dpIndex = dataProductTable.index(Constants.GSI_BY_DOMAIN);
                if (dpIndex != null) {
                    var dpPages = dpIndex.query(dpQuery);
                    if (dpPages != null) {
                        for (var dpPage : dpPages) {
                            for (DataProduct dp : dpPage.items()) {
                                if (items.size() >= maxResults) {
                                    break;
                                }
                                if (dp.getListing() == null || dp.getListing().getListingStatus() != ListingStatus.ACTIVE) {
                                    continue;
                                }
                                if (queryLower != null && !queryLower.isEmpty()
                                        && (dp.getName() == null || !dp.getName().toLowerCase().contains(queryLower))
                                        && (dp.getDescription() == null || !dp.getDescription().toLowerCase().contains(queryLower))) {
                                    continue;
                                }
                                items.add(SearchListingsResponse.fromDataProduct(dp));
                            }
                        }
                    }
                }
            }

            return ResponseUtils.json(200, SearchListingsResponse.builder()
                    .items(items)
                    .nextToken(newNextToken)
                    .totalMatchCount(items.size())
                    .build(), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error searching listings: " + e.getMessage(), mapper);
        }
    }
}
