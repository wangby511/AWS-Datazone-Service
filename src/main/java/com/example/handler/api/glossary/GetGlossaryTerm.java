package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.GlossaryTerm;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetGlossaryTerm implements RouteHandler {

    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final ObjectMapper mapper;

    public GetGlossaryTerm(DynamoDbTable<GlossaryTerm> glossaryTermTable, ObjectMapper mapper) {
        this.glossaryTermTable = glossaryTermTable;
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

            GlossaryTerm term = glossaryTermTable.getItem(Key.builder().partitionValue(identifier).build());
            if (term == null || !domainIdentifier.equals(term.getDomainId())) {
                return ResponseUtils.notFoundError("Glossary term not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, term, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving glossary term: " + e.getMessage(), mapper);
        }
    }
}
