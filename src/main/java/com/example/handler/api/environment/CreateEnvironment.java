package com.example.handler.api.environment;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateEnvironmentRequest;
import com.example.dto.EnvironmentParameter;
import com.example.handler.api.RouteHandler;
import com.example.model.AsyncTaskMessage;
import com.example.model.CustomParameter;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.AsyncTaskType;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AsyncTaskPublisher;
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

public class CreateEnvironment implements RouteHandler {

    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final AsyncTaskPublisher asyncTaskPublisher;
    private final ObjectMapper mapper;

    public CreateEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            ObjectMapper mapper) {
        this(environmentTable, domainTable, projectTable, envProfileTable, null, null, null, mapper);
    }

    public CreateEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(environmentTable, domainTable, projectTable, envProfileTable, membershipTable, userProfileTable, null, mapper);
    }

    public CreateEnvironment(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            AsyncTaskPublisher asyncTaskPublisher,
            ObjectMapper mapper) {
        this.environmentTable = environmentTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.envProfileTable = envProfileTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.asyncTaskPublisher = asyncTaskPublisher;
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

            CreateEnvironmentRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateEnvironmentRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing environment name.", mapper);
            }
            if (reqBody.getProjectIdentifier() == null || reqBody.getProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing projectIdentifier.", mapper);
            }
            if (!reqBody.getProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid projectIdentifier format.", mapper);
            }

            boolean hasProfile = reqBody.getEnvironmentProfileIdentifier() != null
                    && !reqBody.getEnvironmentProfileIdentifier().isBlank();
            boolean hasConfig = reqBody.getEnvironmentConfigurationId() != null
                    && !reqBody.getEnvironmentConfigurationId().isBlank();

            // Domain V1 uses environmentProfileIdentifier; Domain V2 allows environmentConfigurationId without a profile.
            if (!hasProfile && !hasConfig) {
                return ResponseUtils.validationError(
                        "Either environmentProfileIdentifier or environmentConfigurationId must be provided.", mapper);
            }
            if (hasProfile && !reqBody.getEnvironmentProfileIdentifier().matches(Constants.ENVIRONMENT_PROFILE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentProfileIdentifier format.", mapper);
            }
            if (reqBody.getEnvironmentAccountIdentifier() != null && !reqBody.getEnvironmentAccountIdentifier().isBlank()
                    && !reqBody.getEnvironmentAccountIdentifier().matches(Constants.AWS_ACCOUNT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentAccountIdentifier format.", mapper);
            }
            if (reqBody.getEnvironmentAccountRegion() != null && !reqBody.getEnvironmentAccountRegion().isBlank()
                    && !reqBody.getEnvironmentAccountRegion().matches(Constants.AWS_REGION_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentAccountRegion format.", mapper);
            }

            // Cross-resource check 1: parent Domain must exist & be AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create environment when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: parent Project must exist in this Domain & be ACTIVE
            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create environment when project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getProjectIdentifier(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cross-resource check 3 (when profile is provided): EnvironmentProfile must belong to Domain & Project
            EnvironmentProfile profile = null;
            if (hasProfile) {
                profile = envProfileTable.getItem(
                        Key.builder().partitionValue(reqBody.getEnvironmentProfileIdentifier()).build());
                if (profile == null || !domainIdentifier.equals(profile.getDomainId())) {
                    return ResponseUtils.notFoundError("Environment profile not found in this domain.", mapper);
                }
                if (!reqBody.getProjectIdentifier().equals(profile.getProjectId())) {
                    return ResponseUtils.conflictError(
                            "Environment profile does not belong to the specified project.", mapper);
                }
            }

            // Uniqueness check: environment name unique within the same Project
            if (environmentNameExistsInProject(reqBody.getProjectIdentifier(), reqBody.getName())) {
                return ResponseUtils.conflictError(
                        "An environment with name '" + reqBody.getName() + "' already exists in this project.", mapper);
            }

            String now = Instant.now().toString();
            String awsAccountId = firstNonBlank(
                    reqBody.getEnvironmentAccountIdentifier(),
                    profile != null ? profile.getAwsAccountId() : null,
                    IdUtils.resolveDefaultAccountId());
            String awsAccountRegion = firstNonBlank(
                    reqBody.getEnvironmentAccountRegion(),
                    profile != null ? profile.getAwsAccountRegion() : null,
                    IdUtils.resolveDefaultRegion());
            String blueprintId = firstNonBlank(
                    reqBody.getEnvironmentBlueprintIdentifier(),
                    profile != null ? profile.getEnvironmentBlueprintId() : null,
                    null);

            List<CustomParameter> mappedParams = mapUserParameters(
                    reqBody.getUserParameters(),
                    profile != null ? profile.getUserParameters() : null);

            boolean asyncMode = asyncTaskPublisher != null && asyncTaskPublisher.isAsyncEnabled();
            String caller = CallerContextUtils.resolveCallerId(request);
            Environment environment = Environment.builder()
                    .id(IdUtils.generateEnvironmentId())
                    .domainId(domainIdentifier)
                    .projectId(reqBody.getProjectIdentifier())
                    .environmentProfileId(profile != null ? profile.getId() : null)
                    .environmentBlueprintId(blueprintId)
                    .environmentConfigurationId(reqBody.getEnvironmentConfigurationId())
                    .environmentConfigurationName(reqBody.getEnvironmentConfigurationName())
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .awsAccountId(awsAccountId)
                    .awsAccountRegion(awsAccountRegion)
                    .provider(Constants.DEFAULT_ENVIRONMENT_PROVIDER)
                    .status(asyncMode ? EnvironmentStatus.CREATING : EnvironmentStatus.ACTIVE)
                    .glossaryTerms(reqBody.getGlossaryTerms())
                    .userParameters(mappedParams)
                    .createdAt(now)
                    .createdBy(caller)
                    .updatedAt(now)
                    .build();

            environmentTable.putItem(environment);

            if (asyncMode) {
                asyncTaskPublisher.publish(AsyncTaskMessage.builder()
                        .taskType(AsyncTaskType.PROVISION_ENVIRONMENT)
                        .domainId(domainIdentifier)
                        .resourceId(environment.getId())
                        .projectId(environment.getProjectId())
                        .initiatedBy(caller)
                        .enqueuedAt(now)
                        .build());
            }

            return ResponseUtils.json(201, environment, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating environment: " + e.getMessage(), mapper);
        }
    }

    private String firstNonBlank(String first, String second, String fallback) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return fallback;
    }

    /**
     * Maps request or inherited profile parameters into Environment CustomParameter format (uses "name", not "keyName").
     */
    private List<CustomParameter> mapUserParameters(List<EnvironmentParameter> reqParams, List<CustomParameter> profileParams) {
        if (reqParams != null) {
            return reqParams.stream()
                    .map(p -> CustomParameter.builder()
                            .name(p.getName())
                            .value(p.getValue())
                            .build())
                    .collect(Collectors.toList());
        }
        if (profileParams != null) {
            return profileParams.stream()
                    .map(p -> CustomParameter.builder()
                            .name(p.getName() != null ? p.getName() : p.getKeyName())
                            .value(p.getValue() != null ? p.getValue() : p.getDefaultValue())
                            .defaultValue(p.getDefaultValue())
                            .description(p.getDescription())
                            .fieldType(p.getFieldType())
                            .isEditable(p.getIsEditable())
                            .isOptional(p.getIsOptional())
                            .build())
                    .collect(Collectors.toList());
        }
        return null;
    }

    private boolean environmentNameExistsInProject(String projectId, String name) {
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
            if (!page.items().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
