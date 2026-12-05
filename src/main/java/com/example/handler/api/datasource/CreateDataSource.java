package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateDataSourceRequest;
import com.example.dto.FormInput;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSource;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.FormOutput;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnableSetting;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class CreateDataSource implements RouteHandler {

    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateDataSource(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            ObjectMapper mapper) {
        this(dataSourceTable, domainTable, projectTable, environmentTable, null, null, mapper);
    }

    public CreateDataSource(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.dataSourceTable = dataSourceTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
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
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateDataSourceRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateDataSourceRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing data source name.", mapper);
            }
            if (reqBody.getProjectIdentifier() == null || reqBody.getProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing projectIdentifier.", mapper);
            }
            if (!reqBody.getProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid projectIdentifier format.", mapper);
            }
            if (reqBody.getType() == null || reqBody.getType().isBlank()) {
                return ResponseUtils.validationError("Missing data source type.", mapper);
            }

            boolean hasEnv = reqBody.getEnvironmentIdentifier() != null && !reqBody.getEnvironmentIdentifier().isBlank();
            boolean hasConn = reqBody.getConnectionIdentifier() != null && !reqBody.getConnectionIdentifier().isBlank();
            // Domain V1 binds via environmentIdentifier; Domain V2 allows connectionIdentifier.
            if (!hasEnv && !hasConn) {
                return ResponseUtils.validationError(
                        "Either environmentIdentifier or connectionIdentifier must be provided.", mapper);
            }
            if (hasEnv && !reqBody.getEnvironmentIdentifier().matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentIdentifier format.", mapper);
            }
            if (hasConn && !reqBody.getConnectionIdentifier().matches(Constants.CONNECTION_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid connectionIdentifier format.", mapper);
            }

            EnableSetting enableSetting = EnableSetting.ENABLED;
            if (reqBody.getEnableSetting() != null && !reqBody.getEnableSetting().isBlank()) {
                try {
                    enableSetting = EnableSetting.valueOf(reqBody.getEnableSetting());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid enableSetting: must be ENABLED or DISABLED.", mapper);
                }
            }

            List<FormOutput> assetFormsOutput = mapForms(reqBody.getAssetFormsInput());
            if (reqBody.getAssetFormsInput() != null && assetFormsOutput == null) {
                return ResponseUtils.validationError(
                        "Each entry in assetFormsInput requires non-blank formName and typeIdentifier.", mapper);
            }

            // Cross-resource check 1: parent Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create data source when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: owning Project exists in this Domain & ACTIVE
            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create data source when project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getProjectIdentifier(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cross-resource check 3: when environmentIdentifier provided, Environment must exist in Domain, belong to Project & be ACTIVE
            if (hasEnv) {
                Environment env = environmentTable.getItem(Key.builder().partitionValue(reqBody.getEnvironmentIdentifier()).build());
                if (env == null || !domainIdentifier.equals(env.getDomainId())) {
                    return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
                }
                if (!reqBody.getProjectIdentifier().equals(env.getProjectId())) {
                    return ResponseUtils.conflictError(
                            "Environment does not belong to the specified project.", mapper);
                }
                if (env.getStatus() != EnvironmentStatus.ACTIVE) {
                    return ResponseUtils.conflictError(
                            "Cannot create data source when environment status is " + env.getStatus() + ".", mapper);
                }
            }

            // Uniqueness check: data source name unique within the same Project
            if (dataSourceNameExistsInProject(reqBody.getProjectIdentifier(), reqBody.getName())) {
                return ResponseUtils.conflictError(
                        "A data source with name '" + reqBody.getName() + "' already exists in this project.", mapper);
            }

            String now = Instant.now().toString();
            DataSource dataSource = DataSource.builder()
                    .id(IdUtils.generateDataSourceId())
                    .domainId(domainIdentifier)
                    .projectId(reqBody.getProjectIdentifier())
                    .environmentId(hasEnv ? reqBody.getEnvironmentIdentifier() : null)
                    .connectionId(hasConn ? reqBody.getConnectionIdentifier() : null)
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .type(reqBody.getType())
                    .status(DataSourceStatus.READY)
                    .enableSetting(enableSetting)
                    .publishOnImport(Boolean.TRUE.equals(reqBody.getPublishOnImport()))
                    .configuration(reqBody.getConfiguration())
                    .assetFormsOutput(assetFormsOutput)
                    .recommendation(reqBody.getRecommendation())
                    .schedule(reqBody.getSchedule())
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            dataSourceTable.putItem(dataSource);

            // AWS DataZone CreateDataSource returns HTTP 200
            return ResponseUtils.json(200, dataSource, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating data source: " + e.getMessage(), mapper);
        }
    }

    static List<FormOutput> mapForms(List<FormInput> inputs) {
        if (inputs == null) {
            return null;
        }
        List<FormOutput> outputs = new ArrayList<>();
        for (FormInput form : inputs) {
            if (form.getFormName() == null || form.getFormName().isBlank()
                    || form.getTypeIdentifier() == null || form.getTypeIdentifier().isBlank()) {
                return null;
            }
            String rev = (form.getTypeRevision() != null && !form.getTypeRevision().isBlank())
                    ? form.getTypeRevision()
                    : Constants.DEFAULT_TYPE_REVISION;
            outputs.add(FormOutput.builder()
                    .formName(form.getFormName())
                    .typeName(form.getTypeIdentifier())
                    .typeRevision(rev)
                    .content(form.getContent())
                    .build());
        }
        return outputs;
    }

    private boolean dataSourceNameExistsInProject(String projectId, String name) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(projectId).build()))
                .filterExpression(Expression.builder()
                        .expression("#n = :nameVal")
                        .expressionNames(Map.of("#n", "name"))
                        .expressionValues(Map.of(":nameVal", AttributeValue.builder().s(name).build()))
                        .build())
                .build();

        var pages = dataSourceTable.index(Constants.GSI_BY_PROJECT).query(queryReq);
        for (var page : pages) {
            if (!page.items().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
