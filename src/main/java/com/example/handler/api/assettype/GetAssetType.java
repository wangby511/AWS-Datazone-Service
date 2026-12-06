package com.example.handler.api.assettype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.AssetType;
import com.example.utils.FormSchemaValidator;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

public class GetAssetType implements RouteHandler {

    private final DynamoDbTable<AssetType> assetTypeTable;
    private final ObjectMapper mapper;

    public GetAssetType(DynamoDbTable<AssetType> assetTypeTable, ObjectMapper mapper) {
        this.assetTypeTable = assetTypeTable;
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

            Map<String, String> queryParams = request.getQueryStringParameters();
            String revision = (queryParams != null) ? queryParams.get("revision") : null;
            if (revision != null && !revision.isBlank() && !revision.matches(Constants.POSITIVE_INTEGER_REGEX)) {
                return ResponseUtils.validationError("Invalid revision format.", mapper);
            }

            String typeKey = IdUtils.buildTypeKey(domainIdentifier, identifier);
            String sortKey = (revision != null && !revision.isBlank())
                    ? IdUtils.buildAssetRevisionKey(revision)
                    : Constants.ASSET_REVISION_LATEST;

            AssetType assetType = assetTypeTable.getItem(Key.builder()
                    .partitionValue(typeKey)
                    .sortValue(sortKey)
                    .build());

            if (assetType == null && FormSchemaValidator.isManagedType(identifier)) {
                for (AssetType managed : FormSchemaValidator.getManagedAssetTypes(domainIdentifier)) {
                    if (managed.getName().equals(identifier)
                            && (revision == null || revision.isBlank() || revision.equals(managed.getRevision()))) {
                        assetType = managed;
                        break;
                    }
                }
            }

            if (assetType == null) {
                return ResponseUtils.notFoundError("AssetType not found in this domain.", mapper);
            }

            return ResponseUtils.json(200, assetType, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error retrieving asset type: " + e.getMessage(), mapper);
        }
    }
}
