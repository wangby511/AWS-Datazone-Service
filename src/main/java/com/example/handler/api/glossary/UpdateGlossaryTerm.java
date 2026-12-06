package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateGlossaryTermRequest;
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

public class UpdateGlossaryTerm implements RouteHandler {

    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateGlossaryTerm(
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
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.GLOSSARY_TERM_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid glossary term identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateGlossaryTermRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateGlossaryTermRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            GlossaryTermStatus newStatus = null;
            if (reqBody.getStatus() != null && !reqBody.getStatus().isBlank()) {
                try {
                    newStatus = GlossaryTermStatus.valueOf(reqBody.getStatus());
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
                        "Cannot update glossary term when domain status is " + domain.getStatus() + ".", mapper);
            }

            GlossaryTerm existing = glossaryTermTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Glossary term not found in this domain.", mapper);
            }

            Glossary currentGlossary = glossaryTable.getItem(Key.builder().partitionValue(existing.getGlossaryId()).build());
            if (currentGlossary != null) {
                String denied = AuthorizationUtils.checkProjectPermission(
                        request, domainIdentifier, currentGlossary.getOwningProjectId(),
                        AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            String targetGlossaryId = existing.getGlossaryId();
            Glossary effectiveGlossary = currentGlossary;
            if (reqBody.getGlossaryIdentifier() != null && !reqBody.getGlossaryIdentifier().isBlank()
                    && !reqBody.getGlossaryIdentifier().equals(existing.getGlossaryId())) {
                Glossary targetGlossary = glossaryTable.getItem(Key.builder().partitionValue(reqBody.getGlossaryIdentifier()).build());
                if (targetGlossary == null || !domainIdentifier.equals(targetGlossary.getDomainId())) {
                    return ResponseUtils.notFoundError("Target glossary not found in this domain.", mapper);
                }
                if (targetGlossary.getStatus() != GlossaryStatus.ENABLED) {
                    return ResponseUtils.conflictError(
                            "Cannot move term to a glossary with status " + targetGlossary.getStatus() + ".", mapper);
                }
                String targetDenied = AuthorizationUtils.checkProjectPermission(
                        request, domainIdentifier, targetGlossary.getOwningProjectId(),
                        AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
                if (targetDenied != null) {
                    return ResponseUtils.accessDeniedError(targetDenied, mapper);
                }
                targetGlossaryId = targetGlossary.getId();
                effectiveGlossary = targetGlossary;
            }

            if (newStatus == GlossaryTermStatus.ENABLED
                    && effectiveGlossary != null
                    && effectiveGlossary.getStatus() != GlossaryStatus.ENABLED) {
                return ResponseUtils.conflictError(
                        "Cannot enable glossary term while its parent glossary status is "
                                + effectiveGlossary.getStatus() + ".", mapper);
            }

            String targetName = (reqBody.getName() != null && !reqBody.getName().isBlank())
                    ? reqBody.getName().trim()
                    : existing.getName();
            if ((!targetName.equalsIgnoreCase(existing.getName()) || !targetGlossaryId.equals(existing.getGlossaryId()))
                    && termNameExistsInGlossary(targetGlossaryId, targetName, identifier)) {
                return ResponseUtils.conflictError(
                        "A glossary term with name '" + targetName + "' already exists in the target glossary.", mapper);
            }

            if (reqBody.getTermRelations() != null) {
                APIGatewayProxyResponseEvent relErr = validateTermRelations(
                        domainIdentifier, identifier, reqBody.getTermRelations());
                if (relErr != null) {
                    return relErr;
                }
                existing.setTermRelations(reqBody.getTermRelations());
            }

            existing.setGlossaryId(targetGlossaryId);
            existing.setName(targetName);
            if (reqBody.getShortDescription() != null) {
                existing.setShortDescription(reqBody.getShortDescription());
            }
            if (reqBody.getLongDescription() != null) {
                existing.setLongDescription(reqBody.getLongDescription());
            }
            if (newStatus != null) {
                existing.setStatus(newStatus);
            }
            if (reqBody.getUsageRestrictions() != null) {
                existing.setUsageRestrictions(reqBody.getUsageRestrictions());
            }

            existing.setUpdatedAt(Instant.now().toString());
            existing.setUpdatedBy(CallerContextUtils.resolveCallerId(request));
            glossaryTermTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating glossary term: " + e.getMessage(), mapper);
        }
    }

    private boolean termNameExistsInGlossary(String glossaryId, String name, String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(glossaryId).build()))
                .build();
        for (var page : glossaryTermTable.index(Constants.GSI_BY_GLOSSARY).query(req)) {
            for (GlossaryTerm t : page.items()) {
                if (name.equalsIgnoreCase(t.getName()) && !excludeId.equals(t.getId())) {
                    return true;
                }
            }
        }
        return false;
    }

    private APIGatewayProxyResponseEvent validateTermRelations(
            String domainId, String selfId, TermRelations relations) {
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
            if (selfId.equals(targetId)) {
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
