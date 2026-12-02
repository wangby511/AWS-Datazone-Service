package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final ObjectMapper mapper;

    public DeleteDomain(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.envProfileTable = envProfileTable;
        this.environmentTable = environmentTable;
        this.assetTable = assetTable;
        this.dataSourceTable = dataSourceTable;
        this.dataSourceRunTable = dataSourceRunTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String identifier = null;
            if (pathParams != null) {
                identifier = pathParams.get("domainIdentifier");
                if (identifier == null) {
                    identifier = pathParams.get("identifier");
                }
            }

            if (identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing identifier.", mapper);
            }
            if (!identifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid identifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            Boolean skipDeletionCheck = parseBooleanParam(queryParams, "skipDeletionCheck");
            Boolean cascadeDelete = parseBooleanParam(queryParams, "cascadeDelete");
            if (skipDeletionCheck == null || cascadeDelete == null) {
                return ResponseUtils.validationError("skipDeletionCheck and cascadeDelete must be boolean values.", mapper);
            }
            if (skipDeletionCheck && cascadeDelete) {
                return ResponseUtils.validationError("skipDeletionCheck and cascadeDelete cannot both be true.", mapper);
            }

            Domain existing = domainTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            if (!skipDeletionCheck) {
                QueryConditional byDomain = QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(identifier).build()
                );

                if (cascadeDelete) {
                    QueryEnhancedRequest allInDomain = QueryEnhancedRequest.builder()
                            .queryConditional(byDomain)
                            .build();
                    // Delete in dependency order:
                    // DataSourceRuns -> DataSources -> Assets (all revisions) -> Environments -> EnvironmentProfiles -> Projects -> Domain
                    for (var page : dataSourceRunTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (DataSourceRun run : page.items()) {
                            dataSourceRunTable.deleteItem(Key.builder().partitionValue(run.getId()).build());
                        }
                    }
                    for (var page : dataSourceTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (DataSource ds : page.items()) {
                            dataSourceTable.deleteItem(Key.builder().partitionValue(ds.getId()).build());
                        }
                    }
                    for (var page : assetTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Asset asset : page.items()) {
                            assetTable.deleteItem(Key.builder()
                                    .partitionValue(asset.getId())
                                    .sortValue(asset.getRevisionKey())
                                    .build());
                        }
                    }
                    for (var page : environmentTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Environment env : page.items()) {
                            environmentTable.deleteItem(Key.builder().partitionValue(env.getId()).build());
                        }
                    }
                    for (var page : envProfileTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (EnvironmentProfile profile : page.items()) {
                            envProfileTable.deleteItem(Key.builder().partitionValue(profile.getId()).build());
                        }
                    }
                    for (var page : projectTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Project project : page.items()) {
                            projectTable.deleteItem(Key.builder().partitionValue(project.getId()).build());
                        }
                    }
                } else {
                    QueryEnhancedRequest checkOne = QueryEnhancedRequest.builder()
                            .queryConditional(byDomain)
                            .limit(1)
                            .build();

                    var dsIter = dataSourceTable.index(Constants.GSI_BY_DOMAIN).query(checkOne).iterator();
                    if (dsIter.hasNext() && !dsIter.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Domain cannot be deleted while data sources still exist. Delete child resources first or pass skipDeletionCheck=true / cascadeDelete=true.",
                                mapper);
                    }

                    QueryEnhancedRequest checkOneAsset = QueryEnhancedRequest.builder()
                            .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                    .partitionValue(identifier)
                                    .sortValue(Constants.ASSET_REVISION_LATEST)
                                    .build()))
                            .limit(1)
                            .build();

                    var assetIter = assetTable.index(Constants.GSI_BY_DOMAIN).query(checkOneAsset).iterator();
                    if (assetIter.hasNext() && !assetIter.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Domain cannot be deleted while assets still exist. Delete child resources first or pass skipDeletionCheck=true / cascadeDelete=true.",
                                mapper);
                    }
                    var envIter = environmentTable.index(Constants.GSI_BY_DOMAIN).query(checkOne).iterator();
                    if (envIter.hasNext() && !envIter.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Domain cannot be deleted while environments still exist. Delete child resources first or pass skipDeletionCheck=true / cascadeDelete=true.",
                                mapper);
                    }
                    var profileIter = envProfileTable.index(Constants.GSI_BY_DOMAIN).query(checkOne).iterator();
                    if (profileIter.hasNext() && !profileIter.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Domain cannot be deleted while environment profiles still exist. Delete child resources first or pass skipDeletionCheck=true / cascadeDelete=true.",
                                mapper);
                    }
                    var projectIter = projectTable.index(Constants.GSI_BY_DOMAIN).query(checkOne).iterator();
                    if (projectIter.hasNext() && !projectIter.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Domain cannot be deleted while projects still exist. Delete child resources first or pass skipDeletionCheck=true / cascadeDelete=true.",
                                mapper);
                    }
                }
            }

            domainTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.json(202, Map.of("status", DomainStatus.DELETING.name()), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting domain: " + e.getMessage(), mapper);
        }
    }

    private Boolean parseBooleanParam(Map<String, String> queryParams, String name) {
        if (queryParams == null || !queryParams.containsKey(name) || queryParams.get(name) == null) {
            return Boolean.FALSE;
        }
        String val = queryParams.get(name);
        if ("true".equalsIgnoreCase(val)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(val)) {
            return Boolean.FALSE;
        }
        return null;
    }
}
