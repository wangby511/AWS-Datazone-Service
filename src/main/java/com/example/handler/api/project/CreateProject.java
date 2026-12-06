package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateProjectRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.ProjectMembership.MemberDetails;
import com.example.model.ProjectMembership.UserDetails;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.UserDesignation;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.CatalogGovernanceUtils;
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
import java.util.Map;

public class CreateProject implements RouteHandler {

    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final ObjectMapper mapper;

    public CreateProject(DynamoDbTable<Project> projectTable, DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this(projectTable, domainTable, null, null, null, null, null, mapper);
    }

    public CreateProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(projectTable, domainTable, domainUnitTable, membershipTable, userProfileTable, null, null, mapper);
    }

    public CreateProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            ObjectMapper mapper) {
        this.projectTable = projectTable;
        this.domainTable = domainTable;
        this.domainUnitTable = domainUnitTable;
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
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateProjectRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateProjectRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing project name.", mapper);
            }

            // Cross-resource validation: parent Domain must exist and be AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create project when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Uniqueness check: project name must be unique within the same Domain
            if (projectNameExistsInDomain(domainIdentifier, reqBody.getName())) {
                return ResponseUtils.conflictError(
                        "A project with name '" + reqBody.getName() + "' already exists in this domain.", mapper);
            }

            String now = Instant.now().toString();
            String domainUnitId = (reqBody.getDomainUnitId() != null && !reqBody.getDomainUnitId().isBlank())
                    ? reqBody.getDomainUnitId()
                    : domain.getRootDomainUnitId();

            // Cross-resource validation: explicitly supplied domainUnitId must exist in this Domain
            if (reqBody.getDomainUnitId() != null && !reqBody.getDomainUnitId().isBlank() && domainUnitTable != null) {
                DomainUnit unit = domainUnitTable.getItem(Key.builder().partitionValue(domainUnitId).build());
                if (unit == null || !domainIdentifier.equals(unit.getDomainId())) {
                    return ResponseUtils.notFoundError("Domain unit not found in this domain.", mapper);
                }
            }

            APIGatewayProxyResponseEvent termErr = CatalogGovernanceUtils.validateGlossaryTerms(
                    domainIdentifier, reqBody.getGlossaryTerms(), glossaryTermTable, glossaryTable, mapper);
            if (termErr != null) {
                return termErr;
            }

            String caller = CallerContextUtils.resolveCallerId(request);
            String projectId = IdUtils.generateProjectId();
            Project project = Project.builder()
                    .id(projectId)
                    .domainId(domainIdentifier)
                    .domainUnitId(domainUnitId)
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .glossaryTerms(reqBody.getGlossaryTerms())
                    .projectProfileId(reqBody.getProjectProfileId())
                    .projectStatus(ProjectStatus.ACTIVE)
                    .createdAt(now)
                    .createdBy(caller)
                    .lastUpdatedAt(now)
                    .build();

            projectTable.putItem(project);

            // Auto-assign authenticated creator as initial PROJECT_OWNER if they have a UserProfile in this Domain
            if (!CallerContextUtils.isSystemCaller(request) && membershipTable != null && userProfileTable != null) {
                UserProfile creatorProfile = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, caller);
                if (creatorProfile != null) {
                    membershipTable.putItem(ProjectMembership.builder()
                            .projectId(projectId)
                            .memberKey(IdUtils.buildMemberKey(creatorProfile.getId(), null))
                            .domainId(domainIdentifier)
                            .memberDetails(MemberDetails.builder()
                                    .user(UserDetails.builder().userId(creatorProfile.getId()).build())
                                    .build())
                            .designation(UserDesignation.PROJECT_OWNER)
                            .createdAt(now)
                            .createdBy(caller)
                            .build());
                }
            }

            return ResponseUtils.json(201, project, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating project: " + e.getMessage(), mapper);
        }
    }

    private boolean projectNameExistsInDomain(String domainId, String name) {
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
            if (!page.items().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
