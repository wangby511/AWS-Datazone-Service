package com.example.handler.api.assetfilter;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.PaginatedResult;
import com.example.model.StatusEnums.FilterStatus;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ListAssetFilters implements RouteHandler {

    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final DynamoDbTable<Asset> assetTable;
    private final ObjectMapper mapper;

    public ListAssetFilters(
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<Asset> assetTable,
            ObjectMapper mapper) {
        this.assetFilterTable = assetFilterTable;
        this.assetTable = assetTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String assetIdentifier = (pathParams != null) ? pathParams.get("assetIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || assetIdentifier == null || assetIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!assetIdentifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid assetIdentifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            FilterStatus statusFilter = null;
            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            int offset = 0;

            if (queryParams != null) {
                if (queryParams.get("status") != null && !queryParams.get("status").isBlank()) {
                    try {
                        statusFilter = FilterStatus.valueOf(queryParams.get("status"));
                    } catch (IllegalArgumentException e) {
                        return ResponseUtils.validationError("Invalid status filter: " + queryParams.get("status"), mapper);
                    }
                }
                if (queryParams.get("maxResults") != null && !queryParams.get("maxResults").isBlank()) {
                    try {
                        maxResults = Integer.parseInt(queryParams.get("maxResults"));
                        if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                            return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                        }
                    } catch (NumberFormatException e) {
                        return ResponseUtils.validationError("Invalid maxResults parameter.", mapper);
                    }
                }
                if (queryParams.get("nextToken") != null && !queryParams.get("nextToken").isBlank()) {
                    try {
                        offset = Integer.parseInt(queryParams.get("nextToken"));
                        if (offset < 0) {
                            return ResponseUtils.validationError("Invalid nextToken.", mapper);
                        }
                    } catch (NumberFormatException e) {
                        return ResponseUtils.validationError("Invalid nextToken.", mapper);
                    }
                }
            }

            Asset asset = assetTable.getItem(Key.builder()
                    .partitionValue(assetIdentifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (asset == null || !domainIdentifier.equals(asset.getDomainId())) {
                return ResponseUtils.notFoundError("Asset not found in this domain.", mapper);
            }

            QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(assetIdentifier).build()))
                    .build();

            List<AssetFilter> matched = new ArrayList<>();
            for (var page : assetFilterTable.index(Constants.GSI_BY_ASSET).query(queryReq)) {
                for (AssetFilter f : page.items()) {
                    if (!domainIdentifier.equals(f.getDomainId())) {
                        continue;
                    }
                    if (statusFilter != null && f.getStatus() != statusFilter) {
                        continue;
                    }
                    matched.add(f);
                }
            }

            int total = matched.size();
            int fromIdx = Math.min(offset, total);
            int toIdx = Math.min(fromIdx + maxResults, total);
            List<Map<String, Object>> pageItems = new ArrayList<>();
            for (AssetFilter f : matched.subList(fromIdx, toIdx)) {
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("id", f.getId());
                summary.put("domainId", f.getDomainId());
                summary.put("assetId", f.getAssetId());
                summary.put("name", f.getName());
                if (f.getDescription() != null) {
                    summary.put("description", f.getDescription());
                }
                if (f.getEffectiveColumnNames() != null) {
                    summary.put("effectiveColumnNames", f.getEffectiveColumnNames());
                }
                if (f.getEffectiveRowFilter() != null) {
                    summary.put("effectiveRowFilter", f.getEffectiveRowFilter());
                }
                summary.put("status", f.getStatus());
                if (f.getErrorMessage() != null) {
                    summary.put("errorMessage", f.getErrorMessage());
                }
                summary.put("createdAt", f.getCreatedAt());
                pageItems.add(summary);
            }
            String newNextToken = (toIdx < total) ? String.valueOf(toIdx) : null;

            return ResponseUtils.json(200, new PaginatedResult<>(pageItems, newNextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing asset filters: " + e.getMessage(), mapper);
        }
    }
}
