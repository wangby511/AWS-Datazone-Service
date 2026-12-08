package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateDomainRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.Map;

public class UpdateDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateDomain(DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this(domainTable, null, null, mapper);
    }

    public UpdateDomain(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.domainUnitTable = domainUnitTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String identifier = null;
            if (pathParams != null) {
                identifier = pathParams.get("domainIdentifier");
                if (identifier == null) {
                    identifier = pathParams.get("identifier");
                }
            }

            if (identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing identifier.", mapper);
            }
            if (!identifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateDomainRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateDomainRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() != null && reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Domain name cannot be blank.", mapper);
            }
            if (reqBody.getDomainExecutionRole() != null
                    && !reqBody.getDomainExecutionRole().matches(Constants.IAM_ROLE_ARN_REGEX)) {
                return ResponseUtils.validationError("Invalid domainExecutionRole format.", mapper);
            }
            if (reqBody.getServiceRole() != null && !reqBody.getServiceRole().isBlank()
                    && !reqBody.getServiceRole().matches(Constants.IAM_ROLE_ARN_REGEX)) {
                return ResponseUtils.validationError("Invalid serviceRole format.", mapper);
            }

            Domain existing = domainTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (existing.getStatus() == DomainStatus.DELETING || existing.getStatus() == DomainStatus.DELETED) {
                return ResponseUtils.conflictError("Cannot update domain in status " + existing.getStatus() + ".", mapper);
            }

            if (domainUnitTable != null && existing.getRootDomainUnitId() != null) {
                DomainUnit rootUnit = domainUnitTable.getItem(
                        Key.builder().partitionValue(existing.getRootDomainUnitId()).build());
                String denied = AuthorizationUtils.checkDomainUnitOwnerPermission(
                        request, identifier, rootUnit, domainUnitTable, userProfileTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            if (reqBody.getName() != null) {
                existing.setName(reqBody.getName());
            }
            if (reqBody.getDescription() != null) {
                existing.setDescription(reqBody.getDescription());
            }
            if (reqBody.getDomainExecutionRole() != null) {
                existing.setDomainExecutionRole(reqBody.getDomainExecutionRole());
            }
            if (reqBody.getServiceRole() != null) {
                existing.setServiceRole(reqBody.getServiceRole());
            }
            existing.setLastUpdatedAt(Instant.now().toString());

            domainTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating domain: " + e.getMessage(), mapper);
        }
    }
}
