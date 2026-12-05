package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteDataSource implements RouteHandler {

    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteDataSource(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            ObjectMapper mapper) {
        this(dataSourceTable, dataSourceRunTable, null, null, mapper);
    }

    public DeleteDataSource(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.dataSourceTable = dataSourceTable;
        this.dataSourceRunTable = dataSourceRunTable;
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

            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams != null && queryParams.containsKey("retainPermissionsOnRevokeFailure")) {
                String val = queryParams.get("retainPermissionsOnRevokeFailure");
                if (val != null && !"true".equalsIgnoreCase(val) && !"false".equalsIgnoreCase(val)) {
                    return ResponseUtils.validationError("retainPermissionsOnRevokeFailure must be a boolean value.", mapper);
                }
            }

            DataSource existing = dataSourceTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Data source not found in this domain.", mapper);
            }
            if (existing.getStatus() == DataSourceStatus.RUNNING) {
                return ResponseUtils.conflictError("Cannot delete a data source while a run is in progress.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Clean up historical DataSourceRun records; imported Assets remain owned by the Project
            QueryEnhancedRequest runsByDs = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .build();
            for (var page : dataSourceRunTable.index(Constants.GSI_BY_DATA_SOURCE).query(runsByDs)) {
                for (DataSourceRun run : page.items()) {
                    dataSourceRunTable.deleteItem(Key.builder().partitionValue(run.getId()).build());
                }
            }

            dataSourceTable.deleteItem(Key.builder().partitionValue(identifier).build());

            existing.setStatus(DataSourceStatus.DELETING);
            // AWS DataZone DeleteDataSource returns HTTP 200 with the deleted DataSource payload
            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting data source: " + e.getMessage(), mapper);
        }
    }
}
