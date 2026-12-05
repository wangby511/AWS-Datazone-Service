package com.example.handler.api.userprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.StatusEnums.UserProfileType;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;

import java.util.Map;

public class GetUserProfile implements RouteHandler {

    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public GetUserProfile(DynamoDbTable<UserProfile> userProfileTable, ObjectMapper mapper) {
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String userIdentifier = (pathParams != null) ? pathParams.get("userIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || userIdentifier == null || userIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }

            UserProfileType expectedType = null;
            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams != null && queryParams.get("type") != null && !queryParams.get("type").isBlank()) {
                try {
                    expectedType = UserProfileType.valueOf(queryParams.get("type"));
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid type parameter: " + queryParams.get("type"), mapper);
                }
            }

            UserProfile profile = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, userIdentifier);
            if (profile == null || (expectedType != null && profile.getType() != expectedType)) {
                return ResponseUtils.notFoundError("User profile not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, profile, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving user profile: " + e.getMessage(), mapper);
        }
    }
}
