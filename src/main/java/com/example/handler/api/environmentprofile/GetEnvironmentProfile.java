package com.example.handler.api.environmentprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.EnvironmentProfile;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetEnvironmentProfile implements RouteHandler {

    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final ObjectMapper mapper;

    public GetEnvironmentProfile(DynamoDbTable<EnvironmentProfile> envProfileTable, ObjectMapper mapper) {
        this.envProfileTable = envProfileTable;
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
            if (!identifier.matches(Constants.ENVIRONMENT_PROFILE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environment profile identifier format.", mapper);
            }

            EnvironmentProfile profile = envProfileTable.getItem(Key.builder().partitionValue(identifier).build());
            if (profile == null || !domainIdentifier.equals(profile.getDomainId())) {
                return ResponseUtils.notFoundError("Environment profile not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, profile, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving environment profile: " + e.getMessage(), mapper);
        }
    }
}
