package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.GlossaryStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteGlossary implements RouteHandler {

    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteGlossary(
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.glossaryTable = glossaryTable;
        this.glossaryTermTable = glossaryTermTable;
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

            // AWS DataZone invariant 1: glossary must be DISABLED before deletion
            if (existing.getStatus() != GlossaryStatus.DISABLED) {
                return ResponseUtils.conflictError(
                        "Glossary must be DISABLED before it can be deleted. Current status: " + existing.getStatus() + ".",
                        mapper);
            }

            // AWS DataZone invariant 2: glossary must not contain child glossary terms
            QueryEnhancedRequest checkTerms = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .limit(1)
                    .build();
            var termIter = glossaryTermTable.index(Constants.GSI_BY_GLOSSARY).query(checkTerms).iterator();
            if (termIter.hasNext() && !termIter.next().items().isEmpty()) {
                return ResponseUtils.conflictError(
                        "Cannot delete glossary while glossary terms still exist. Delete child terms first.", mapper);
            }

            glossaryTable.deleteItem(Key.builder().partitionValue(identifier).build());
            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting glossary: " + e.getMessage(), mapper);
        }
    }
}
