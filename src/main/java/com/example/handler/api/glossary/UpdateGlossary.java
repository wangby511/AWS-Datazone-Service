package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateGlossaryRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Glossary;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.GlossaryStatus;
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
import java.util.Map;

public class UpdateGlossary implements RouteHandler {

    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateGlossary(
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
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
            if (!identifier.matches(Constants.GLOSSARY_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid glossary identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateGlossaryRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateGlossaryRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            GlossaryStatus newStatus = null;
            if (reqBody.getStatus() != null && !reqBody.getStatus().isBlank()) {
                try {
                    newStatus = GlossaryStatus.valueOf(reqBody.getStatus());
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
                        "Cannot update glossary when domain status is " + domain.getStatus() + ".", mapper);
            }

            Glossary existing = glossaryTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Glossary not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (reqBody.getName() != null && !reqBody.getName().isBlank()) {
                String newName = reqBody.getName().trim();
                if (!newName.equalsIgnoreCase(existing.getName()) && glossaryNameExists(domainIdentifier, newName, identifier)) {
                    return ResponseUtils.conflictError(
                            "A glossary with name '" + newName + "' already exists in this domain.", mapper);
                }
                existing.setName(newName);
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }
            if (newStatus != null) {
                existing.setStatus(newStatus);
            }
            if (reqBody.getUsageRestrictions() != null) {
                existing.setUsageRestrictions(reqBody.getUsageRestrictions());
            }

            existing.setUpdatedAt(Instant.now().toString());
            existing.setUpdatedBy(CallerContextUtils.resolveCallerId(request));
            glossaryTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating glossary: " + e.getMessage(), mapper);
        }
    }

    private boolean glossaryNameExists(String domainId, String name, String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        for (var page : glossaryTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (Glossary g : page.items()) {
                if (name.equalsIgnoreCase(g.getName()) && !excludeId.equals(g.getId())) {
                    return true;
                }
            }
        }
        return false;
    }
}
