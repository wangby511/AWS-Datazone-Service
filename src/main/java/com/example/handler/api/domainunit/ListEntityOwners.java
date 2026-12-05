package com.example.handler.api.domainunit;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.DomainUnit;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.StatusEnums.DataZoneEntityType;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ListEntityOwners implements RouteHandler {

    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final ObjectMapper mapper;

    public ListEntityOwners(DynamoDbTable<DomainUnit> domainUnitTable, ObjectMapper mapper) {
        this.domainUnitTable = domainUnitTable;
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

            DomainUnit unit = domainUnitTable.getItem(Key.builder().partitionValue(entityIdentifier).build());
            if (unit == null || !domainIdentifier.equals(unit.getDomainId())) {
                return ResponseUtils.notFoundError("Domain unit not found in this domain.", mapper);
            }

            List<DomainUnitOwnerProperties> owners = (unit.getOwners() != null)
                    ? unit.getOwners()
                    : Collections.emptyList();

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("owners", owners);
            return ResponseUtils.json(200, resp, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing entity owners: " + e.getMessage(), mapper);
        }
    }
}
