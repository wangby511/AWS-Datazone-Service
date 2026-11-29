package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public GetDomain(DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this.domainTable = domainTable;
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

            Domain domain = domainTable.getItem(Key.builder().partitionValue(identifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            return ResponseUtils.json(200, domain, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving domain: " + e.getMessage(), mapper);
        }
    }
}
