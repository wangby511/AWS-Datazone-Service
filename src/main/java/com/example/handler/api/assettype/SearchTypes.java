package com.example.handler.api.assettype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.SearchTypesRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.AssetType;
import com.example.model.Domain;
import com.example.model.FormType;
import com.example.model.StatusEnums.TypesSearchScope;
import com.example.utils.FormSchemaValidator;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SearchTypes implements RouteHandler {

    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public SearchTypes(
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this.assetTypeTable = assetTypeTable;
        this.formTypeTable = formTypeTable;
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

            SearchTypesRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), SearchTypesRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getSearchScope() == null || reqBody.getSearchScope().isBlank()) {
                return ResponseUtils.validationError("Missing searchScope.", mapper);
            }
            TypesSearchScope scope;
            try {
                scope = TypesSearchScope.valueOf(reqBody.getSearchScope());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid searchScope: " + reqBody.getSearchScope(), mapper);
            }

            if (reqBody.getManaged() == null) {
                return ResponseUtils.validationError("Missing managed boolean flag.", mapper);
            }

            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            if (reqBody.getMaxResults() != null) {
                maxResults = reqBody.getMaxResults();
                if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                    return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                }
            }

            int offset = 0;
            if (reqBody.getNextToken() != null && !reqBody.getNextToken().isBlank()) {
                try {
                    offset = Integer.parseInt(reqBody.getNextToken());
                    if (offset < 0) {
                        return ResponseUtils.validationError("Invalid nextToken.", mapper);
                    }
                } catch (NumberFormatException e) {
                    return ResponseUtils.validationError("Invalid nextToken.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            String queryText = (reqBody.getSearchText() != null) ? reqBody.getSearchText().trim().toLowerCase() : null;
            List<Map<String, Object>> matched = new ArrayList<>();

            if (scope == TypesSearchScope.ASSET_TYPE) {
                if (Boolean.TRUE.equals(reqBody.getManaged())) {
                    for (AssetType at : FormSchemaValidator.getManagedAssetTypes(domainIdentifier)) {
                        if (matchesText(at.getName(), at.getDescription(), queryText)) {
                            matched.add(Map.of("assetTypeItem", at));
                        }
                    }
                } else {
                    QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                            .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                    .partitionValue(domainIdentifier)
                                    .sortValue(Constants.ASSET_REVISION_LATEST)
                                    .build()))
                            .build();
                    for (var page : assetTypeTable.index(Constants.GSI_BY_DOMAIN).query(queryReq)) {
                        for (AssetType at : page.items()) {
                            if (matchesText(at.getName(), at.getDescription(), queryText)) {
                                matched.add(Map.of("assetTypeItem", at));
                            }
                        }
                    }
                }
            } else if (scope == TypesSearchScope.FORM_TYPE) {
                if (Boolean.TRUE.equals(reqBody.getManaged())) {
                    for (FormType ft : FormSchemaValidator.getManagedFormTypes(domainIdentifier)) {
                        if (matchesText(ft.getName(), ft.getDescription(), queryText)) {
                            matched.add(Map.of("formTypeItem", ft));
                        }
                    }
                } else {
                    QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                            .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                    .partitionValue(domainIdentifier)
                                    .sortValue(Constants.ASSET_REVISION_LATEST)
                                    .build()))
                            .build();
                    for (var page : formTypeTable.index(Constants.GSI_BY_DOMAIN).query(queryReq)) {
                        for (FormType ft : page.items()) {
                            if (matchesText(ft.getName(), ft.getDescription(), queryText)) {
                                matched.add(Map.of("formTypeItem", ft));
                            }
                        }
                    }
                }
            }

            int total = matched.size();
            int fromIdx = Math.min(offset, total);
            int toIdx = Math.min(fromIdx + maxResults, total);
            List<Map<String, Object>> pageItems = matched.subList(fromIdx, toIdx);
            String newNextToken = (toIdx < total) ? String.valueOf(toIdx) : null;

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("items", pageItems);
            body.put("totalMatchCount", total);
            if (newNextToken != null) {
                body.put("nextToken", newNextToken);
            }

            return ResponseUtils.json(200, body, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error searching types: " + e.getMessage(), mapper);
        }
    }

    private boolean matchesText(String name, String description, String queryLower) {
        if (queryLower == null || queryLower.isEmpty()) {
            return true;
        }
        return (name != null && name.toLowerCase().contains(queryLower))
                || (description != null && description.toLowerCase().contains(queryLower));
    }
}
