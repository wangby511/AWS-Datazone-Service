package com.example.handler.api.environmentprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateEnvironmentProfileRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.CustomParameter;
import com.example.model.Domain;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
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

public class CreateEnvironmentProfile implements RouteHandler {

    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateEnvironmentProfile(
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this(envProfileTable, domainTable, projectTable, null, null, mapper);
    }

    public CreateEnvironmentProfile(
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.envProfileTable = envProfileTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateEnvironmentProfileRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateEnvironmentProfileRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing environment profile name.", mapper);
            }
            if (reqBody.getProjectIdentifier() == null || reqBody.getProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing projectIdentifier.", mapper);
            }
            if (!reqBody.getProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid projectIdentifier format.", mapper);
            }
            if (reqBody.getEnvironmentBlueprintIdentifier() == null || reqBody.getEnvironmentBlueprintIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing environmentBlueprintIdentifier.", mapper);
            }
            if (!reqBody.getEnvironmentBlueprintIdentifier().matches(Constants.BLUEPRINT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentBlueprintIdentifier format.", mapper);
            }
            if (reqBody.getAwsAccountId() != null && !reqBody.getAwsAccountId().isBlank()
                    && !reqBody.getAwsAccountId().matches(Constants.AWS_ACCOUNT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid awsAccountId format.", mapper);
            }
            if (reqBody.getAwsAccountRegion() != null && !reqBody.getAwsAccountRegion().isBlank()
                    && !reqBody.getAwsAccountRegion().matches(Constants.AWS_REGION_REGEX)) {
                return ResponseUtils.validationError("Invalid awsAccountRegion format.", mapper);
            }

            // Cross-resource check 1: parent Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create environment profile when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: owning Project exists, belongs to Domain & is ACTIVE
            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create environment profile when project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getProjectIdentifier(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Uniqueness check: profile name unique within the Domain
            if (profileNameExistsInDomain(domainIdentifier, reqBody.getName())) {
                return ResponseUtils.conflictError(
                        "An environment profile with name '" + reqBody.getName() + "' already exists in this domain.", mapper);
            }

            String now = Instant.now().toString();
            String awsAccountId = (reqBody.getAwsAccountId() != null && !reqBody.getAwsAccountId().isBlank())
                    ? reqBody.getAwsAccountId()
                    : IdUtils.resolveDefaultAccountId();
            String awsAccountRegion = (reqBody.getAwsAccountRegion() != null && !reqBody.getAwsAccountRegion().isBlank())
                    ? reqBody.getAwsAccountRegion()
                    : IdUtils.resolveDefaultRegion();

            EnvironmentProfile profile = EnvironmentProfile.builder()
                    .id(IdUtils.generateEnvironmentProfileId())
                    .domainId(domainIdentifier)
                    .projectId(reqBody.getProjectIdentifier())
                    .environmentBlueprintId(reqBody.getEnvironmentBlueprintIdentifier())
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .awsAccountId(awsAccountId)
                    .awsAccountRegion(awsAccountRegion)
                    .userParameters(normalizeProfileParameters(reqBody.getUserParameters()))
                    .createdAt(now)
                    .createdBy(CallerContextUtils.resolveCallerId(request))
                    .updatedAt(now)
                    .build();

            envProfileTable.putItem(profile);

            return ResponseUtils.json(201, profile, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating environment profile: " + e.getMessage(), mapper);
        }
    }

    private List<CustomParameter> normalizeProfileParameters(List<CustomParameter> params) {
        if (params == null) {
            return null;
        }
        return params.stream()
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
    }

    private boolean profileNameExistsInDomain(String domainId, String name) {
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
            if (!page.items().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
