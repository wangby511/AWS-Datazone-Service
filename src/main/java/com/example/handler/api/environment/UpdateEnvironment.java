package com.example.handler.api.environment;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateEnvironmentRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.CustomParameter;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class UpdateEnvironment implements RouteHandler {

    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(environmentTable, domainTable, null, null, mapper);
    }

    public UpdateEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.environmentTable = environmentTable;
        this.domainTable = domainTable;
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
            if (!identifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environment identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateEnvironmentRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateEnvironmentRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() != null && reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Environment name cannot be blank.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update environment when domain status is " + domain.getStatus() + ".", mapper);
            }

            Environment existing = environmentTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
            }
            if (existing.getStatus() == EnvironmentStatus.DELETING || existing.getStatus() == EnvironmentStatus.DELETED) {
                return ResponseUtils.conflictError(
                        "Cannot update environment in status " + existing.getStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getName() != null && !reqBody.getName().equals(existing.getName())) {
                if (environmentNameExistsInProject(existing.getProjectId(), reqBody.getName(), existing.getId())) {
                    return ResponseUtils.conflictError(
                            "An environment with name '" + reqBody.getName() + "' already exists in this project.", mapper);
                }
                existing.setName(reqBody.getName());
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }
            if (reqBody.getGlossaryTerms() != null) {
                existing.setGlossaryTerms(reqBody.getGlossaryTerms());
            }
            if (reqBody.getUserParameters() != null) {
                List<CustomParameter> mapped = reqBody.getUserParameters().stream()
                        .map(p -> CustomParameter.builder()
                                .name(p.getName())
                                .value(p.getValue())
                                .build())
                        .collect(Collectors.toList());
                existing.setUserParameters(mapped);
            }
            existing.setUpdatedAt(Instant.now().toString());

            environmentTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating environment: " + e.getMessage(), mapper);
        }
    }

    private boolean environmentNameExistsInProject(String projectId, String name, String excludeId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(projectId).build()))
                .filterExpression(Expression.builder()
                        .expression("#n = :nameVal")
                        .expressionNames(Map.of("#n", "name"))
                        .expressionValues(Map.of(":nameVal", AttributeValue.builder().s(name).build()))
                        .build())
                .build();

        var pages = environmentTable.index(Constants.GSI_BY_PROJECT).query(queryReq);
        for (var page : pages) {
            for (Environment item : page.items()) {
                if (!excludeId.equals(item.getId())) {
                    return true;
                }
            }
        }
        return false;
    }
}
