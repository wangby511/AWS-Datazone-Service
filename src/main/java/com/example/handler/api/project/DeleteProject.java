package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Project;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class DeleteProject implements RouteHandler {

    private final DynamoDbTable<Project> projectTable;
    private final ObjectMapper mapper;

    public DeleteProject(DynamoDbTable<Project> projectTable, ObjectMapper mapper) {
        this.projectTable = projectTable;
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

            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams != null && queryParams.containsKey("skipDeletionCheck")) {
                String skipVal = queryParams.get("skipDeletionCheck");
                if (skipVal != null && !"true".equalsIgnoreCase(skipVal) && !"false".equalsIgnoreCase(skipVal)) {
                    return ResponseUtils.validationError("skipDeletionCheck must be a boolean value.", mapper);
                }
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(identifier).build());

            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }

            projectTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.empty(202);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting project: " + e.getMessage(), mapper);
        }
    }
}
