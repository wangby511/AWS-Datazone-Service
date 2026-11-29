package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final ObjectMapper mapper;

    public DeleteDomain(DynamoDbTable<Domain> domainTable, DynamoDbTable<Project> projectTable, ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String identifier = null;
            if (pathParams != null) {
                identifier = pathParams.get("domainIdentifier");
                if (identifier == null) {
                    identifier = pathParams.get("identifier");
                }
            }

            if (identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing identifier.", mapper);
            }
            if (!identifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid identifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            Boolean skipDeletionCheck = parseBooleanParam(queryParams, "skipDeletionCheck");
            Boolean cascadeDelete = parseBooleanParam(queryParams, "cascadeDelete");
            if (skipDeletionCheck == null || cascadeDelete == null) {
                return ResponseUtils.validationError("skipDeletionCheck and cascadeDelete must be boolean values.", mapper);
            }
            if (skipDeletionCheck && cascadeDelete) {
                return ResponseUtils.validationError("skipDeletionCheck and cascadeDelete cannot both be true.", mapper);
            }

            Domain existing = domainTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            if (!skipDeletionCheck) {
                QueryConditional byDomain = QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(identifier).build()
                );

                if (cascadeDelete) {
                    var pages = projectTable.index(Constants.GSI_BY_DOMAIN)
                            .query(QueryEnhancedRequest.builder().queryConditional(byDomain).build());
                    for (var page : pages) {
                        for (Project project : page.items()) {
                            projectTable.deleteItem(Key.builder().partitionValue(project.getId()).build());
                        }
                    }
                } else {
                    var pageIterator = projectTable.index(Constants.GSI_BY_DOMAIN)
                            .query(QueryEnhancedRequest.builder().queryConditional(byDomain).limit(1).build())
                            .iterator();
                    if (pageIterator.hasNext() && !pageIterator.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Domain cannot be deleted while projects still exist. Delete child projects first or pass skipDeletionCheck=true / cascadeDelete=true.",
                                mapper);
                    }
                }
            }

            domainTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.json(202, Map.of("status", DomainStatus.DELETING.name()), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting domain: " + e.getMessage(), mapper);
        }
    }

    private Boolean parseBooleanParam(Map<String, String> queryParams, String name) {
        if (queryParams == null || !queryParams.containsKey(name) || queryParams.get(name) == null) {
            return Boolean.FALSE;
        }
        String val = queryParams.get(name);
        if ("true".equalsIgnoreCase(val)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(val)) {
            return Boolean.FALSE;
        }
        return null;
    }
}
