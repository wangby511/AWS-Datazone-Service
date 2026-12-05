package com.example.handler.api.membership;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ListProjectMemberships implements RouteHandler {

    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<Project> projectTable;
    private final ObjectMapper mapper;

    public ListProjectMemberships(
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this.membershipTable = membershipTable;
        this.projectTable = projectTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String projectIdentifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || projectIdentifier == null || projectIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!projectIdentifier.matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid project identifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            Map<String, AttributeValue> exclusiveStartKey = null;
            boolean scanForward = true;

            if (queryParams != null) {
                if (queryParams.containsKey("maxResults") && queryParams.get("maxResults") != null) {
                    try {
                        maxResults = Integer.parseInt(queryParams.get("maxResults"));
                        if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                            return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                        }
                    } catch (NumberFormatException e) {
                        return ResponseUtils.validationError("Invalid maxResults parameter.", mapper);
                    }
                }
                if (queryParams.containsKey("nextToken") && queryParams.get("nextToken") != null) {
                    try {
                        exclusiveStartKey = PaginationUtils.decodeToken(queryParams.get("nextToken"));
                    } catch (IllegalArgumentException e) {
                        return ResponseUtils.validationError("Invalid nextToken format.", mapper);
                    }
                }
                String sortOrder = queryParams.get("sortOrder");
                if (sortOrder != null && !sortOrder.isBlank()) {
                    if ("DESCENDING".equalsIgnoreCase(sortOrder)) {
                        scanForward = false;
                    } else if (!"ASCENDING".equalsIgnoreCase(sortOrder)) {
                        return ResponseUtils.validationError("Invalid sortOrder: " + sortOrder, mapper);
                    }
                }
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(projectIdentifier).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }

            QueryEnhancedRequest.Builder qBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(projectIdentifier).build()))
                    .scanIndexForward(scanForward)
                    .limit(maxResults);
            if (exclusiveStartKey != null) {
                qBuilder.exclusiveStartKey(exclusiveStartKey);
            }

            List<Map<String, Object>> members = new ArrayList<>();
            String nextToken = null;
            var iter = membershipTable.query(qBuilder.build()).iterator();
            if (iter.hasNext()) {
                Page<ProjectMembership> page = iter.next();
                for (ProjectMembership m : page.items()) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("memberDetails", m.getMemberDetails());
                    item.put("designation", m.getDesignation());
                    members.add(item);
                }
                if (page.lastEvaluatedKey() != null && !page.lastEvaluatedKey().isEmpty()) {
                    nextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
                }
            }

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("members", members);
            if (nextToken != null) {
                resp.put("nextToken", nextToken);
            }
            return ResponseUtils.json(200, resp, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing project memberships: " + e.getMessage(), mapper);
        }
    }
}
