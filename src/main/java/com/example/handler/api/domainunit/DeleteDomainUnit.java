package com.example.handler.api.domainunit;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.Project;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteDomainUnit implements RouteHandler {

    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteDomainUnit(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this(domainUnitTable, domainTable, projectTable, null, mapper);
    }

    public DeleteDomainUnit(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.domainUnitTable = domainUnitTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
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
            if (!identifier.matches(Constants.DOMAIN_UNIT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid domain unit identifier format.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            // Cannot delete root domain unit directly
            if (identifier.equals(domain.getRootDomainUnitId())) {
                return ResponseUtils.conflictError("Cannot delete the root domain unit of a domain.", mapper);
            }

            DomainUnit existing = domainUnitTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Domain unit not found in this domain.", mapper);
            }

            // Cascading DomainUnit Owner RBAC check
            String denied = AuthorizationUtils.checkDomainUnitOwnerPermission(
                    request, domainIdentifier, existing, domainUnitTable, userProfileTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            QueryEnhancedRequest checkOne = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                    .limit(1)
                    .build();

            // Check 1: cannot delete while child DomainUnits still exist
            var childIter = domainUnitTable.index(Constants.GSI_BY_PARENT).query(checkOne).iterator();
            if (childIter.hasNext() && !childIter.next().items().isEmpty()) {
                return ResponseUtils.conflictError(
                        "Domain unit cannot be deleted while child domain units still exist.", mapper);
            }

            // Check 2: cannot delete while Projects still belong to this DomainUnit
            var projIter = projectTable.index(Constants.GSI_BY_DOMAIN_UNIT).query(checkOne).iterator();
            if (projIter.hasNext() && !projIter.next().items().isEmpty()) {
                return ResponseUtils.conflictError(
                        "Domain unit cannot be deleted while projects still exist under this domain unit.", mapper);
            }

            domainUnitTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.json(200, Map.of(), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting domain unit: " + e.getMessage(), mapper);
        }
    }
}
