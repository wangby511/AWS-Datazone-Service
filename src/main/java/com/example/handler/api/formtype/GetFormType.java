package com.example.handler.api.formtype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.FormType;
import com.example.utils.FormSchemaValidator;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetFormType implements RouteHandler {

    private final DynamoDbTable<FormType> formTypeTable;
    private final ObjectMapper mapper;

    public GetFormType(DynamoDbTable<FormType> formTypeTable, ObjectMapper mapper) {
        this.formTypeTable = formTypeTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String formTypeIdentifier = (pathParams != null) ? pathParams.get("formTypeIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || formTypeIdentifier == null || formTypeIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            String revision = (queryParams != null) ? queryParams.get("revision") : null;
            if (revision != null && !revision.isBlank() && !revision.matches(Constants.POSITIVE_INTEGER_REGEX)) {
                return ResponseUtils.validationError("Invalid revision format.", mapper);
            }

            String typeKey = IdUtils.buildTypeKey(domainIdentifier, formTypeIdentifier);
            String sortKey = (revision != null && !revision.isBlank())
                    ? IdUtils.buildAssetRevisionKey(revision)
                    : Constants.ASSET_REVISION_LATEST;

            FormType formType = formTypeTable.getItem(Key.builder()
                    .partitionValue(typeKey)
                    .sortValue(sortKey)
                    .build());

            if (formType == null && FormSchemaValidator.isManagedType(formTypeIdentifier)) {
                for (FormType managed : FormSchemaValidator.getManagedFormTypes(domainIdentifier)) {
                    if (managed.getName().equals(formTypeIdentifier)
                            && (revision == null || revision.isBlank() || revision.equals(managed.getRevision()))) {
                        formType = managed;
                        break;
                    }
                }
            }

            if (formType == null) {
                return ResponseUtils.notFoundError("FormType not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, formType, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving form type: " + e.getMessage(), mapper);
        }
    }
}
