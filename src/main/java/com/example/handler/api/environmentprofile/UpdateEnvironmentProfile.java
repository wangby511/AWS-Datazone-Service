package com.example.handler.api.environmentprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateEnvironmentProfileRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.CustomParameter;
import com.example.model.Domain;
import com.example.model.EnvironmentProfile;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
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

public class UpdateEnvironmentProfile implements RouteHandler {

    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateEnvironmentProfile(
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(envProfileTable, domainTable, null, null, mapper);
    }

    public UpdateEnvironmentProfile(
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.envProfileTable = envProfileTable;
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
            if (!identifier.matches(Constants.ENVIRONMENT_PROFILE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environment profile identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateEnvironmentProfileRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateEnvironmentProfileRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() != null && reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Environment profile name cannot be blank.", mapper);
            }
            if (reqBody.getAwsAccountId() != null && !reqBody.getAwsAccountId().isBlank()
                    && !reqBody.getAwsAccountId().matches(Constants.AWS_ACCOUNT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid awsAccountId format.", mapper);
            }
            if (reqBody.getAwsAccountRegion() != null && !reqBody.getAwsAccountRegion().isBlank()
                    && !reqBody.getAwsAccountRegion().matches(Constants.AWS_REGION_REGEX)) {
                return ResponseUtils.validationError("Invalid awsAccountRegion format.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update environment profile when domain status is " + domain.getStatus() + ".", mapper);
            }

            EnvironmentProfile existing = envProfileTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Environment profile not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getName() != null && !reqBody.getName().equals(existing.getName())) {
                if (profileNameExistsInDomain(domainIdentifier, reqBody.getName(), existing.getId())) {
                    return ResponseUtils.conflictError(
                            "An environment profile with name '" + reqBody.getName() + "' already exists in this domain.", mapper);
                }
                existing.setName(reqBody.getName());
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }
            if (reqBody.getAwsAccountId() != null && !reqBody.getAwsAccountId().isBlank()) {
                existing.setAwsAccountId(reqBody.getAwsAccountId());
            }
            if (reqBody.getAwsAccountRegion() != null && !reqBody.getAwsAccountRegion().isBlank()) {
                existing.setAwsAccountRegion(reqBody.getAwsAccountRegion());
            }
            if (reqBody.getUserParameters() != null) {
                List<CustomParameter> normalized = reqBody.getUserParameters().stream()
                        .map(p -> CustomParameter.builder()
                                .keyName(p.getKeyName() != null ? p.getKeyName() : p.getName())
                                .value(p.getValue())
                                .defaultValue(p.getDefaultValue())
                                .description(p.getDescription())
                                .fieldType(p.getFieldType())
                                .isEditable(p.getIsEditable())
                                .isOptional(p.getIsOptional())
                                .isUpdateSupported(p.getIsUpdateSupported())
                                .build())
                        .collect(Collectors.toList());
                existing.setUserParameters(normalized);
            }
            existing.setUpdatedAt(Instant.now().toString());

            envProfileTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating environment profile: " + e.getMessage(), mapper);
        }
    }

    private boolean profileNameExistsInDomain(String domainId, String name, String excludeId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .filterExpression(Expression.builder()
                        .expression("#n = :nameVal")
                        .expressionNames(Map.of("#n", "name"))
                        .expressionValues(Map.of(":nameVal", AttributeValue.builder().s(name).build()))
                        .build())
                .build();

        var pages = envProfileTable.index(Constants.GSI_BY_DOMAIN).query(queryReq);
        for (var page : pages) {
            for (EnvironmentProfile item : page.items()) {
                if (!excludeId.equals(item.getId())) {
                    return true;
                }
            }
        }
        return false;
    }
}
