package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateGlossaryTermRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.GlossaryTerm.TermRelations;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.GlossaryStatus;
import com.example.model.StatusEnums.GlossaryTermStatus;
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
import java.util.List;
import java.util.Map;

public class CreateGlossaryTerm implements RouteHandler {

    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateGlossaryTerm(
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.glossaryTermTable = glossaryTermTable;
        this.glossaryTable = glossaryTable;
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
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateGlossaryTermRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateGlossaryTermRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getGlossaryIdentifier() == null || reqBody.getGlossaryIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing glossaryIdentifier.", mapper);
            }
            if (!reqBody.getGlossaryIdentifier().matches(Constants.GLOSSARY_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid glossaryIdentifier format.", mapper);
            }
            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing glossary term name.", mapper);
            }

            GlossaryTermStatus status = GlossaryTermStatus.ENABLED;
            if (reqBody.getStatus() != null && !reqBody.getStatus().isBlank()) {
                try {
                    status = GlossaryTermStatus.valueOf(reqBody.getStatus());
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
                        "Cannot create glossary term when domain status is " + domain.getStatus() + ".", mapper);
            }

            Glossary glossary = glossaryTable.getItem(Key.builder().partitionValue(reqBody.getGlossaryIdentifier()).build());
            if (glossary == null || !domainIdentifier.equals(glossary.getDomainId())) {
                return ResponseUtils.notFoundError("Parent glossary not found in this domain.", mapper);
            }
            if (glossary.getStatus() != GlossaryStatus.ENABLED) {
                return ResponseUtils.conflictError(
                        "Cannot create glossary term in a glossary with status " + glossary.getStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, glossary.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            String name = reqBody.getName().trim();
            if (termNameExistsInGlossary(glossary.getId(), name, null)) {
                return ResponseUtils.conflictError(
                        "A glossary term with name '" + name + "' already exists in this glossary.", mapper);
            }

            // Validate termRelations target IDs exist in the same domain
            APIGatewayProxyResponseEvent relErr = validateTermRelations(
                    domainIdentifier, null, reqBody.getTermRelations());
            if (relErr != null) {
                return relErr;
            }

            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            GlossaryTerm term = GlossaryTerm.builder()
                    .id(IdUtils.generateGlossaryTermId())
                    .domainId(domainIdentifier)
                    .glossaryId(glossary.getId())
                    .name(name)
                    .shortDescription(reqBody.getShortDescription())
                    .longDescription(reqBody.getLongDescription())
                    .status(status)
                    .termRelations(reqBody.getTermRelations())
                    .usageRestrictions(reqBody.getUsageRestrictions())
                    .createdAt(now)
                    .createdBy(caller)
                    .updatedAt(now)
                    .updatedBy(caller)
                    .build();

            glossaryTermTable.putItem(term);
            return ResponseUtils.json(201, term, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating glossary term: " + e.getMessage(), mapper);
        }
    }

    private boolean termNameExistsInGlossary(String glossaryId, String name, String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(glossaryId).build()))
                .build();
        for (var page : glossaryTermTable.index(Constants.GSI_BY_GLOSSARY).query(req)) {
            for (GlossaryTerm t : page.items()) {
                if (name.equalsIgnoreCase(t.getName()) && (excludeId == null || !excludeId.equals(t.getId()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private APIGatewayProxyResponseEvent validateTermRelations(
            String domainId, String selfId, TermRelations relations) {
        if (relations == null) {
            return null;
        }
        APIGatewayProxyResponseEvent err = validateRelationTargets(domainId, selfId, "isA", relations.getIsA());
        if (err != null) {
            return err;
        }
        return validateRelationTargets(domainId, selfId, "classifies", relations.getClassifies());
    }

    private APIGatewayProxyResponseEvent validateRelationTargets(
            String domainId, String selfId, String relName, List<String> targetIds) {
        if (targetIds == null) {
            return null;
        }
        for (String targetId : targetIds) {
            if (targetId == null || targetId.isBlank()) {
                return ResponseUtils.validationError("termRelations." + relName + " cannot contain blank IDs.", mapper);
            }
            if (selfId != null && selfId.equals(targetId)) {
                return ResponseUtils.validationError("Glossary term cannot reference itself in termRelations." + relName + ".", mapper);
            }
            GlossaryTerm target = glossaryTermTable.getItem(Key.builder().partitionValue(targetId).build());
            if (target == null || !domainId.equals(target.getDomainId())) {
                return ResponseUtils.notFoundError(
                        "Related glossary term '" + targetId + "' in termRelations." + relName + " not found in this domain.",
                        mapper);
            }
        }
        return null;
    }
}
