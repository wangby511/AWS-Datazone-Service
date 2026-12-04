package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.SubscriptionTarget;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetSubscriptionTarget implements RouteHandler {

    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final ObjectMapper mapper;

    public GetSubscriptionTarget(DynamoDbTable<SubscriptionTarget> targetTable, ObjectMapper mapper) {
        this.targetTable = targetTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String environmentIdentifier = CreateSubscriptionTarget.resolveEnvId(pathParams);
            String targetIdentifier = (pathParams != null) ? pathParams.get("targetIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || environmentIdentifier == null || environmentIdentifier.isBlank()
                    || targetIdentifier == null || targetIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!environmentIdentifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentIdentifier format.", mapper);
            }
            if (!targetIdentifier.matches(Constants.SUBSCRIPTION_TARGET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription target identifier format.", mapper);
            }

            SubscriptionTarget target = targetTable.getItem(Key.builder().partitionValue(targetIdentifier).build());
            if (target == null
                    || !domainIdentifier.equals(target.getDomainId())
                    || !environmentIdentifier.equals(target.getEnvironmentId())) {
                return ResponseUtils.notFoundError("Subscription target not found in this environment.", mapper);
            }

            return ResponseUtils.json(200, target, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving subscription target: " + e.getMessage(), mapper);
        }
    }
}
