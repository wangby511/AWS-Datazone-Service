package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.SubscriptionGrant;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class DeleteSubscriptionGrant implements RouteHandler {

    private final DynamoDbTable<SubscriptionGrant> grantTable;
    private final ObjectMapper mapper;

    public DeleteSubscriptionGrant(DynamoDbTable<SubscriptionGrant> grantTable, ObjectMapper mapper) {
        this.grantTable = grantTable;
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
            if (!identifier.matches(Constants.SUBSCRIPTION_GRANT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription grant identifier format.", mapper);
            }

            SubscriptionGrant existing = grantTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Subscription grant not found in this domain.", mapper);
            }

            grantTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting subscription grant: " + e.getMessage(), mapper);
        }
    }
}
