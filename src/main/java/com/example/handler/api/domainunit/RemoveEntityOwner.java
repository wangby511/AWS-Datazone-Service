package com.example.handler.api.domainunit;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.EntityOwnerRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.DomainUnit.DomainUnitGroupProperties;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.DomainUnit.DomainUnitUserProperties;
import com.example.model.StatusEnums.DataZoneEntityType;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class RemoveEntityOwner implements RouteHandler {

    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public RemoveEntityOwner(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(domainUnitTable, userProfileTable, null, mapper);
    }

    public RemoveEntityOwner(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this.domainUnitTable = domainUnitTable;
        this.userProfileTable = userProfileTable;
        this.domainTable = domainTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String entityTypeStr = (pathParams != null) ? pathParams.get("entityType") : null;
            String entityIdentifier = (pathParams != null) ? pathParams.get("entityIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || entityTypeStr == null || entityTypeStr.isBlank()
                    || entityIdentifier == null || entityIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            try {
                DataZoneEntityType.valueOf(entityTypeStr);
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Unsupported entityType: " + entityTypeStr, mapper);
            }
            if (!entityIdentifier.matches(Constants.DOMAIN_UNIT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid entityIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            EntityOwnerRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), EntityOwnerRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getOwner() == null) {
                return ResponseUtils.validationError("Missing owner.", mapper);
            }
            String userId = (reqBody.getOwner().getUser() != null) ? reqBody.getOwner().getUser().getUserIdentifier() : null;
            String groupId = (reqBody.getOwner().getGroup() != null) ? reqBody.getOwner().getGroup().getGroupIdentifier() : null;
            boolean hasUser = userId != null && !userId.isBlank();
            boolean hasGroup = groupId != null && !groupId.isBlank();
            if (hasUser == hasGroup) {
                return ResponseUtils.validationError("owner must specify exactly one of user or group.", mapper);
            }

            DomainUnit unit = domainUnitTable.getItem(Key.builder().partitionValue(entityIdentifier).build());
            if (unit == null || !domainIdentifier.equals(unit.getDomainId())) {
                return ResponseUtils.notFoundError("Domain unit not found in this domain.", mapper);
            }

            // Cascading DomainUnit Owner RBAC check
            String denied = AuthorizationUtils.checkDomainUnitOwnerPermission(
                    request, domainIdentifier, unit, domainUnitTable, userProfileTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            DomainUnitOwnerProperties target;
            if (hasUser) {
                UserProfile profile = AuthorizationUtils.resolveUserProfile(userProfileTable, domainIdentifier, userId);
                String resolvedId = (profile != null) ? profile.getId() : userId.trim();
                target = DomainUnitOwnerProperties.builder()
                        .user(DomainUnitUserProperties.builder().userId(resolvedId).build())
                        .build();
            } else {
                target = DomainUnitOwnerProperties.builder()
                        .group(DomainUnitGroupProperties.builder().groupId(groupId.trim()).build())
                        .build();
            }

            List<DomainUnitOwnerProperties> owners = (unit.getOwners() != null)
                    ? new ArrayList<>(unit.getOwners())
                    : new ArrayList<>();
            boolean exists = owners.stream().anyMatch(o -> AddEntityOwner.sameOwner(o, target));
            if (!exists) {
                return ResponseUtils.notFoundError("Specified owner not found on this domain unit.", mapper);
            }

            // Prevent removing the last owner of the root DomainUnit
            if (domainTable != null && owners.size() <= 1) {
                Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
                if (domain != null && unit.getId().equals(domain.getRootDomainUnitId())) {
                    return ResponseUtils.conflictError(
                            "Cannot remove the last owner from the root domain unit.", mapper);
                }
            }

            owners.removeIf(o -> AddEntityOwner.sameOwner(o, target));

            unit.setOwners(owners);
            unit.setLastUpdatedAt(Instant.now().toString());
            unit.setLastUpdatedBy(CallerContextUtils.resolveCallerId(request));
            domainUnitTable.putItem(unit);

            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error removing entity owner: " + e.getMessage(), mapper);
        }
    }
}
