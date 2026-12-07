package com.example.handler.api.dataproduct;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataProduct;
import com.example.model.PaginatedResult;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ListDataProductRevisions implements RouteHandler {

    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public ListDataProductRevisions(DynamoDbTable<DataProduct> dataProductTable, ObjectMapper mapper) {
        this.dataProductTable = dataProductTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.DATA_PRODUCT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data product identifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            int offset = 0;
            if (queryParams != null) {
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

            DataProduct latest = dataProductTable.getItem(Key.builder()
                    .partitionValue(identifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (latest == null || !domainIdentifier.equals(latest.getDomainId())) {
                return ResponseUtils.notFoundError("Data product not found in this domain.", mapper);
            }

            QueryEnhancedRequest allRevs = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.sortBeginsWith(Key.builder()
                            .partitionValue(identifier)
                            .sortValue(Constants.ASSET_REVISION_PREFIX)
                            .build()))
                    .build();

            List<DataProduct> revisions = new ArrayList<>();
            for (var page : dataProductTable.query(allRevs)) {
                for (DataProduct rev : page.items()) {
                    if (domainIdentifier.equals(rev.getDomainId())) {
                        revisions.add(rev);
                    }
                }
            }

            revisions.sort(Comparator.comparingInt((DataProduct dp) -> Integer.parseInt(dp.getRevision())).reversed());

            int total = revisions.size();
            int fromIdx = Math.min(offset, total);
            int toIdx = Math.min(fromIdx + maxResults, total);

            List<Map<String, Object>> summaries = new ArrayList<>();
            for (DataProduct rev : revisions.subList(fromIdx, toIdx)) {
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("id", rev.getId());
                summary.put("domainId", rev.getDomainId());
                summary.put("revision", rev.getRevision());
                summary.put("createdAt", rev.getCreatedAt());
                summary.put("createdBy", rev.getCreatedBy());
                summaries.add(summary);
            }

            String newNextToken = (toIdx < total) ? String.valueOf(toIdx) : null;
            return ResponseUtils.json(200, new PaginatedResult<>(summaries, newNextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing data product revisions: " + e.getMessage(), mapper);
        }
    }
}
