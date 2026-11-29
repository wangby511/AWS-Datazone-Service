package com.example.handler.api.environment;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Environment;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class DeleteEnvironment implements RouteHandler {

    private final DynamoDbTable<Environment> environmentTable;
    private final ObjectMapper mapper;

    public DeleteEnvironment(DynamoDbTable<Environment> environmentTable, ObjectMapper mapper) {
        this.environmentTable = environmentTable;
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
            if (!identifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environment identifier format.", mapper);
            }

            Environment environment = environmentTable.getItem(Key.builder().partitionValue(identifier).build());
            if (environment == null || !domainIdentifier.equals(environment.getDomainId())) {
                return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
            }

            environmentTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting environment: " + e.getMessage(), mapper);
        }
    }
}
