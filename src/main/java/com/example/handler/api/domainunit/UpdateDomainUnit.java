package com.example.handler.api.domainunit;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateDomainUnitRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.Map;

public class UpdateDomainUnit implements RouteHandler {

    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateDomainUnit(
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(domainUnitTable, domainTable, null, mapper);
    }

    public UpdateDomainUnit(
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
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateDomainUnitRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateDomainUnitRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot update domain unit when domain status is " + domain.getStatus() + ".", mapper);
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

            if (reqBody.getName() != null && !reqBody.getName().isBlank()) {
                if (reqBody.getName().length() > 128) {
                    return ResponseUtils.validationError("Domain unit name must be at most 128 characters.", mapper);
                }
                if (existing.getParentDomainUnitId() != null
                        && !reqBody.getName().equalsIgnoreCase(existing.getName())
                        && CreateDomainUnit.siblingNameExists(
                                domainUnitTable, existing.getParentDomainUnitId(), reqBody.getName(), existing.getId())) {
                    return ResponseUtils.conflictError(
                            "A domain unit with name '" + reqBody.getName() + "' already exists under this parent.", mapper);
                }
                existing.setName(reqBody.getName());
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }

            existing.setLastUpdatedAt(Instant.now().toString());
            existing.setLastUpdatedBy(CallerContextUtils.resolveCallerId(request));
            domainUnitTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating domain unit: " + e.getMessage(), mapper);
        }
    }
}
