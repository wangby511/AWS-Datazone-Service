package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateDataSourceRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSource;
import com.example.model.Domain;
import com.example.model.FormOutput;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnableSetting;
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

public class UpdateDataSource implements RouteHandler {

    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateDataSource(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(dataSourceTable, domainTable, null, null, mapper);
    }

    public UpdateDataSource(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.dataSourceTable = dataSourceTable;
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
            if (!identifier.matches(Constants.DATA_SOURCE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data source identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateDataSourceRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateDataSourceRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() != null && reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Data source name cannot be blank.", mapper);
            }

            EnableSetting enableSetting = null;
            if (reqBody.getEnableSetting() != null && !reqBody.getEnableSetting().isBlank()) {
                try {
                    enableSetting = EnableSetting.valueOf(reqBody.getEnableSetting());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid enableSetting: must be ENABLED or DISABLED.", mapper);
                }
            }

            List<FormOutput> assetFormsOutput = null;
            if (reqBody.getAssetFormsInput() != null) {
                assetFormsOutput = CreateDataSource.mapForms(reqBody.getAssetFormsInput());
                if (assetFormsOutput == null) {
                    return ResponseUtils.validationError(
                            "Each entry in assetFormsInput requires non-blank formName and typeIdentifier.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update data source when domain status is " + domain.getStatus() + ".", mapper);
            }

            DataSource existing = dataSourceTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Data source not found in this domain.", mapper);
            }
            if (existing.getStatus() == DataSourceStatus.RUNNING || existing.getStatus() == DataSourceStatus.DELETING) {
                return ResponseUtils.conflictError(
                        "Cannot update data source while status is " + existing.getStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getName() != null && !reqBody.getName().equals(existing.getName())) {
                if (dataSourceNameExistsInProject(existing.getProjectId(), reqBody.getName(), existing.getId())) {
                    return ResponseUtils.conflictError(
                            "A data source with name '" + reqBody.getName() + "' already exists in this project.", mapper);
                }
                existing.setName(reqBody.getName());
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }
            if (enableSetting != null) {
                existing.setEnableSetting(enableSetting);
            }
            if (reqBody.getPublishOnImport() != null) {
                existing.setPublishOnImport(reqBody.getPublishOnImport());
            }
            if (reqBody.getConfiguration() != null) {
                existing.setConfiguration(reqBody.getConfiguration());
            }
            if (assetFormsOutput != null) {
                existing.setAssetFormsOutput(assetFormsOutput);
            }
            if (reqBody.getRecommendation() != null) {
                existing.setRecommendation(reqBody.getRecommendation());
            }
            if (reqBody.getSchedule() != null) {
                existing.setSchedule(reqBody.getSchedule());
            }
            existing.setUpdatedAt(Instant.now().toString());

            dataSourceTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating data source: " + e.getMessage(), mapper);
        }
    }

    private boolean dataSourceNameExistsInProject(String projectId, String name, String excludeId) {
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
            for (DataSource item : page.items()) {
                if (!excludeId.equals(item.getId())) {
                    return true;
                }
            }
        }
        return false;
    }
}
