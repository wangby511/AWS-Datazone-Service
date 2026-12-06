package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateGlossaryRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Glossary;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.GlossaryStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.CatalogGovernanceUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.time.Instant;
import java.util.Map;

public class CreateGlossary implements RouteHandler {

    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateGlossary(
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.glossaryTable = glossaryTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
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

            CreateGlossaryRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateGlossaryRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing glossary name.", mapper);
            }
            if (reqBody.getOwningProjectIdentifier() == null || reqBody.getOwningProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing owningProjectIdentifier.", mapper);
            }
            if (!reqBody.getOwningProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid owningProjectIdentifier format.", mapper);
            }

            GlossaryStatus status = GlossaryStatus.ENABLED;
            if (reqBody.getStatus() != null && !reqBody.getStatus().isBlank()) {
                try {
                    status = GlossaryStatus.valueOf(reqBody.getStatus());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid status: " + reqBody.getStatus(), mapper);
                }
            }

            APIGatewayProxyResponseEvent restrictionErr = CatalogGovernanceUtils.validateUsageRestrictions(
                    reqBody.getUsageRestrictions(), mapper);
            if (restrictionErr != null) {
                return restrictionErr;
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create glossary when domain status is " + domain.getStatus() + ".", mapper);
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getOwningProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Owning project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create glossary when owning project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getOwningProjectIdentifier(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            String name = reqBody.getName().trim();
            if (glossaryNameExists(domainIdentifier, name, null)) {
                return ResponseUtils.conflictError(
                        "A glossary with name '" + name + "' already exists in this domain.", mapper);
            }

            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            Glossary glossary = Glossary.builder()
                    .id(IdUtils.generateGlossaryId())
                    .domainId(domainIdentifier)
                    .owningProjectId(reqBody.getOwningProjectIdentifier())
                    .name(name)
                    .description(reqBody.getDescription())
                    .status(status)
                    .usageRestrictions(reqBody.getUsageRestrictions())
                    .createdAt(now)
                    .createdBy(caller)
                    .updatedAt(now)
                    .updatedBy(caller)
                    .build();

            glossaryTable.putItem(glossary);
            return ResponseUtils.json(201, glossary, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating glossary: " + e.getMessage(), mapper);
        }
    }

    private boolean glossaryNameExists(String domainId, String name, String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        for (var page : glossaryTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (Glossary g : page.items()) {
                if (name.equalsIgnoreCase(g.getName()) && (excludeId == null || !excludeId.equals(g.getId()))) {
                    return true;
                }
            }
        }
        return false;
    }
}
