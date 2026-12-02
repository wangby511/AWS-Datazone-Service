package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataSource;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteProject implements RouteHandler {

    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final ObjectMapper mapper;

    public DeleteProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            ObjectMapper mapper) {
        this.projectTable = projectTable;
        this.environmentTable = environmentTable;
        this.envProfileTable = envProfileTable;
        this.assetTable = assetTable;
        this.dataSourceTable = dataSourceTable;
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
            if (!identifier.matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid project identifier format.", mapper);
            }

            boolean skipDeletionCheck = false;
            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams != null && queryParams.containsKey("skipDeletionCheck")) {
                String skipVal = queryParams.get("skipDeletionCheck");
                if ("true".equalsIgnoreCase(skipVal)) {
                    skipDeletionCheck = true;
                } else if (skipVal != null && !"false".equalsIgnoreCase(skipVal)) {
                    return ResponseUtils.validationError("skipDeletionCheck must be a boolean value.", mapper);
                }
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(identifier).build());

            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }

            if (!skipDeletionCheck) {
                QueryEnhancedRequest byProject = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                        .limit(1)
                        .build();

                var dsPages = dataSourceTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (dsPages.hasNext() && !dsPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while data sources still exist. Delete data sources first or pass skipDeletionCheck=true.",
                            mapper);
                }

                var envPages = environmentTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (envPages.hasNext() && !envPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while environments still exist. Delete environments first or pass skipDeletionCheck=true.",
                            mapper);
                }

                var profilePages = envProfileTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (profilePages.hasNext() && !profilePages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while environment profiles still exist. Delete environment profiles first or pass skipDeletionCheck=true.",
                            mapper);
                }

                QueryEnhancedRequest assetsByProject = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                .partitionValue(identifier)
                                .sortValue(Constants.ASSET_REVISION_LATEST)
                                .build()))
                        .limit(1)
                        .build();
                var assetPages = assetTable.index(Constants.GSI_BY_PROJECT).query(assetsByProject).iterator();
                if (assetPages.hasNext() && !assetPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while assets still exist. Delete assets first or pass skipDeletionCheck=true.",
                            mapper);
                }
            }

            projectTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.empty(202);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting project: " + e.getMessage(), mapper);
        }
    }
}
