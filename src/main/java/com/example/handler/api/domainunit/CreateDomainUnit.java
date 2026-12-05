package com.example.handler.api.domainunit;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateDomainUnitRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.DomainUnit.DomainUnitUserProperties;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class CreateDomainUnit implements RouteHandler {

    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateDomainUnit(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(domainUnitTable, domainTable, null, mapper);
    }

    public CreateDomainUnit(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.domainUnitTable = domainUnitTable;
        this.domainTable = domainTable;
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

            CreateDomainUnitRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateDomainUnitRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing domain unit name.", mapper);
            }
            if (reqBody.getName().length() > 128) {
                return ResponseUtils.validationError("Domain unit name must be at most 128 characters.", mapper);
            }
            if (reqBody.getParentDomainUnitIdentifier() == null
                    || !reqBody.getParentDomainUnitIdentifier().matches(Constants.DOMAIN_UNIT_ID_REGEX)) {
                return ResponseUtils.validationError("Missing or invalid parentDomainUnitIdentifier.", mapper);
            }

            // Cross-resource check 1: Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create domain unit when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: Parent DomainUnit exists in this Domain
            DomainUnit parent = domainUnitTable.getItem(
                    Key.builder().partitionValue(reqBody.getParentDomainUnitIdentifier()).build());
            if (parent == null || !domainIdentifier.equals(parent.getDomainId())) {
                return ResponseUtils.notFoundError("Parent domain unit not found in this domain.", mapper);
            }

            // Cascading DomainUnit Owner RBAC check on parent (and its ancestor chain)
            String denied = AuthorizationUtils.checkDomainUnitOwnerPermission(
                    request, domainIdentifier, parent, domainUnitTable, userProfileTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Build ancestor lineage (immediate parent -> ... -> root) and enforce AWS DataZone depth limit (max 5 levels)
            List<String> ancestors = new ArrayList<>();
            ancestors.add(parent.getId());
            if (parent.getAncestorDomainUnitIds() != null) {
                ancestors.addAll(parent.getAncestorDomainUnitIds());
            }
            if (ancestors.size() >= Constants.MAX_DOMAIN_UNIT_DEPTH) {
                return ResponseUtils.validationError(
                        "Domain unit hierarchy cannot exceed " + Constants.MAX_DOMAIN_UNIT_DEPTH + " levels.", mapper);
            }

            // Uniqueness check: sibling name must be unique under the same parent
            if (siblingNameExists(parent.getId(), reqBody.getName(), null)) {
                return ResponseUtils.conflictError(
                        "A domain unit with name '" + reqBody.getName() + "' already exists under this parent.", mapper);
            }

            String caller = CallerContextUtils.resolveCallerId(request);
            List<DomainUnitOwnerProperties> owners = new ArrayList<>();
            if (!CallerContextUtils.isSystemCaller(request)) {
                UserProfile callerProfile = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, caller);
                String ownerUserId = (callerProfile != null) ? callerProfile.getId() : caller;
                owners.add(DomainUnitOwnerProperties.builder()
                        .user(DomainUnitUserProperties.builder().userId(ownerUserId).build())
                        .build());
            }

            String now = Instant.now().toString();
            DomainUnit unit = DomainUnit.builder()
                    .id(IdUtils.generateDomainUnitId())
                    .domainId(domainIdentifier)
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .parentDomainUnitId(parent.getId())
                    .ancestorDomainUnitIds(ancestors)
                    .owners(owners)
                    .createdAt(now)
                    .createdBy(caller)
                    .lastUpdatedAt(now)
                    .lastUpdatedBy(caller)
                    .build();

            domainUnitTable.putItem(unit);

            return ResponseUtils.json(201, unit, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating domain unit: " + e.getMessage(), mapper);
        }
    }

    static boolean siblingNameExists(
            DynamoDbTable<DomainUnit> table,
            String parentId,
            String name,
            String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(parentId).build()))
                .build();
        for (var page : table.index(Constants.GSI_BY_PARENT).query(req)) {
            for (DomainUnit child : page.items()) {
                if (name.equalsIgnoreCase(child.getName())
                        && (excludeId == null || !excludeId.equals(child.getId()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean siblingNameExists(String parentId, String name, String excludeId) {
        return siblingNameExists(domainUnitTable, parentId, name, excludeId);
    }
}
