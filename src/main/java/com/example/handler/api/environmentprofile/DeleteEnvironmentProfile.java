package com.example.handler.api.environmentprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.ProjectMembership;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteEnvironmentProfile implements RouteHandler {

    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteEnvironmentProfile(
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            ObjectMapper mapper) {
        this(envProfileTable, environmentTable, null, null, mapper);
    }

    public DeleteEnvironmentProfile(
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.envProfileTable = envProfileTable;
        this.environmentTable = environmentTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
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

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, profile.getProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cross-resource check: cannot delete profile while environments still reference it
            QueryEnhancedRequest envCheck = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .limit(1)
                    .build();
            var envPages = environmentTable.index(Constants.GSI_BY_PROFILE).query(envCheck).iterator();
            if (envPages.hasNext() && !envPages.next().items().isEmpty()) {
                return ResponseUtils.conflictError(
                        "Environment profile cannot be deleted while environments are still using it.", mapper);
            }

            envProfileTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting environment profile: " + e.getMessage(), mapper);
        }
    }
}
