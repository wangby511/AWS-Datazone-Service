package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Glossary;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetGlossary implements RouteHandler {

    private final DynamoDbTable<Glossary> glossaryTable;
    private final ObjectMapper mapper;

    public GetGlossary(DynamoDbTable<Glossary> glossaryTable, ObjectMapper mapper) {
        this.glossaryTable = glossaryTable;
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

            Glossary glossary = glossaryTable.getItem(Key.builder().partitionValue(identifier).build());
            if (glossary == null || !domainIdentifier.equals(glossary.getDomainId())) {
                return ResponseUtils.notFoundError("Glossary not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, glossary, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving glossary: " + e.getMessage(), mapper);
        }
    }
}
