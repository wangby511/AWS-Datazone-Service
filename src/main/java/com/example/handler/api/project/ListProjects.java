package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.PaginatedResult;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.IdUtils;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class ListProjects implements RouteHandler {

    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public ListProjects(DynamoDbTable<Project> projectTable, DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this(projectTable, domainTable, null, null, mapper);
    }

    public ListProjects(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.projectTable = projectTable;
        this.domainTable = domainTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> queryParams = request.getQueryStringParameters();
            Map<String, String> pathParams = request.getPathParameters();

            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            String nextToken = (queryParams != null) ? queryParams.get("nextToken") : null;
            String nameFilter = (queryParams != null) ? queryParams.get("name") : null;
            String userIdentifier = (queryParams != null) ? queryParams.get("userIdentifier") : null;
            String groupIdentifier = (queryParams != null) ? queryParams.get("groupIdentifier") : null;

            boolean hasUser = userIdentifier != null && !userIdentifier.isBlank();
            boolean hasGroup = groupIdentifier != null && !groupIdentifier.isBlank();
            if (hasUser && hasGroup) {
                return ResponseUtils.validationError(
                        "Cannot specify both userIdentifier and groupIdentifier.", mapper);
            }

            int maxNumber = Constants.DEFAULT_MAX_RESULTS;
            if (queryParams != null && queryParams.containsKey("maxResults")) {
                try {
                    maxNumber = Integer.parseInt(queryParams.get("maxResults"));
                } catch (NumberFormatException e) {
                    return ResponseUtils.validationError("Invalid maxResults parameter.", mapper);
                }
                if (maxNumber < Constants.MIN_MAX_RESULTS || maxNumber > Constants.MAX_MAX_RESULTS) {
                    return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                }
            }

            // Member-scoped lookup via ProjectMembership GSI by-member (matches AWS DataZone ListProjects)
            if ((hasUser || hasGroup) && membershipTable != null) {
                String memberKey;
                if (hasUser) {
                    UserProfile profile = AuthorizationUtils.resolveUserProfile(
                            userProfileTable, domainIdentifier, userIdentifier);
                    String resolvedUserId = (profile != null) ? profile.getId() : userIdentifier.trim();
                    memberKey = IdUtils.buildMemberKey(resolvedUserId, null);
                } else {
                    memberKey = IdUtils.buildMemberKey(null, groupIdentifier);
                }

                QueryEnhancedRequest byMember = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(memberKey).build()))
                        .build();

                List<Project> memberProjects = new ArrayList<>();
                for (var page : membershipTable.index(Constants.GSI_BY_MEMBER).query(byMember)) {
                    for (ProjectMembership membership : page.items()) {
                        if (!domainIdentifier.equals(membership.getDomainId())) {
                            continue;
                        }
                        Project proj = projectTable.getItem(
                                Key.builder().partitionValue(membership.getProjectId()).build());
                        if (proj == null || !domainIdentifier.equals(proj.getDomainId())) {
                            continue;
                        }
                        if (nameFilter != null && !nameFilter.isBlank()
                                && (proj.getName() == null || !proj.getName().contains(nameFilter))) {
                            continue;
                        }
                        memberProjects.add(proj);
                        if (memberProjects.size() >= maxNumber) {
                            break;
                        }
                    }
                    if (memberProjects.size() >= maxNumber) {
                        break;
                    }
                }
                return ResponseUtils.json(200, new PaginatedResult<>(memberProjects, null), mapper);
            }

            QueryEnhancedRequest.Builder queryBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(
                            Key.builder().partitionValue(domainIdentifier).build()
                    ))
                    .limit(maxNumber);

            if (nameFilter != null && !nameFilter.isBlank()) {
                queryBuilder.filterExpression(Expression.builder()
                        .expression("contains(#n, :nameVal)")
                        .expressionNames(Map.of("#n", "name"))
                        .expressionValues(Map.of(":nameVal", AttributeValue.builder().s(nameFilter).build()))
                        .build());
            }

            if (nextToken != null && !nextToken.isEmpty()) {
                Map<String, AttributeValue> key = PaginationUtils.decodeToken(nextToken);
                if (key == null
                        || !key.containsKey("id")
                        || !key.containsKey("domainId")
                        || !domainIdentifier.equals(key.get("domainId").s())) {
                    return ResponseUtils.validationError("Invalid nextToken.", mapper);
                }
                queryBuilder.exclusiveStartKey(key);
            }

            var pageIterator = projectTable.index(Constants.GSI_BY_DOMAIN).query(queryBuilder.build()).iterator();
            List<Project> items = Collections.emptyList();
            String newNextToken = null;

            if (pageIterator.hasNext()) {
                var page = pageIterator.next();
                items = page.items();
                newNextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
            }

            PaginatedResult<Project> result = new PaginatedResult<>(items, newNextToken);
            return ResponseUtils.json(200, result, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing projects: " + e.getMessage(), mapper);
        }
    }
}
