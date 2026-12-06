package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateProjectRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.CatalogGovernanceUtils;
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
import java.util.Map;

public class UpdateProject implements RouteHandler {

    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final ObjectMapper mapper;

    public UpdateProject(DynamoDbTable<Project> projectTable, DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this(projectTable, domainTable, null, null, null, null, mapper);
    }

    public UpdateProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(projectTable, domainTable, membershipTable, userProfileTable, null, null, mapper);
    }

    public UpdateProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            ObjectMapper mapper) {
        this.projectTable = projectTable;
        this.domainTable = domainTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.glossaryTermTable = glossaryTermTable;
        this.glossaryTable = glossaryTable;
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
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateProjectRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateProjectRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() != null && reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Project name cannot be blank.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update project when domain status is " + domain.getStatus() + ".", mapper);
            }

            Project existing = projectTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }
            if (existing.getProjectStatus() == ProjectStatus.DELETING) {
                return ResponseUtils.conflictError("Cannot update project while it is being deleted.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, identifier,
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getName() != null && !reqBody.getName().equals(existing.getName())) {
                if (projectNameExistsInDomain(domainIdentifier, reqBody.getName(), existing.getId())) {
                    return ResponseUtils.conflictError(
                            "A project with name '" + reqBody.getName() + "' already exists in this domain.", mapper);
                }
                existing.setName(reqBody.getName());
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }
            if (reqBody.getGlossaryTerms() != null) {
                APIGatewayProxyResponseEvent termErr = CatalogGovernanceUtils.validateGlossaryTerms(
                        domainIdentifier, reqBody.getGlossaryTerms(), glossaryTermTable, glossaryTable, mapper);
                if (termErr != null) {
                    return termErr;
                }
                existing.setGlossaryTerms(reqBody.getGlossaryTerms());
            }
            existing.setLastUpdatedAt(Instant.now().toString());
            existing.setLastUpdatedBy(CallerContextUtils.resolveCallerId(request));

            projectTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating project: " + e.getMessage(), mapper);
        }
    }

    private boolean projectNameExistsInDomain(String domainId, String name, String excludeProjectId) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .filterExpression(Expression.builder()
                        .expression("#n = :nameVal")
                        .expressionNames(Map.of("#n", "name"))
                        .expressionValues(Map.of(":nameVal", AttributeValue.builder().s(name).build()))
                        .build())
                .build();

        var pages = projectTable.index(Constants.GSI_BY_DOMAIN).query(queryReq);
        for (var page : pages) {
            for (Project item : page.items()) {
                if (!excludeProjectId.equals(item.getId())) {
                    return true;
                }
            }
        }
        return false;
    }
}
