package com.example.handler.api.assettype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetType;
import com.example.model.ProjectMembership;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.FormSchemaValidator;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Collections;
import java.util.Map;

public class DeleteAssetType implements RouteHandler {

    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteAssetType(
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.assetTypeTable = assetTypeTable;
        this.assetTable = assetTable;
        this.membershipTable = membershipTable;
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
            if (FormSchemaValidator.isManagedType(identifier)) {
                return ResponseUtils.conflictError("Cannot delete AWS managed AssetType.", mapper);
            }

            String typeKey = IdUtils.buildTypeKey(domainIdentifier, identifier);
            AssetType latest = assetTypeTable.getItem(Key.builder()
                    .partitionValue(typeKey)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (latest == null) {
                return ResponseUtils.notFoundError("AssetType not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, latest.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Guard: cannot delete AssetType while active Assets still use it
            if (assetTable != null && isUsedByAnyAsset(domainIdentifier, latest.getName())) {
                return ResponseUtils.conflictError(
                        "Cannot delete AssetType '" + latest.getName()
                                + "' because it is still assigned to one or more Assets.", mapper);
            }

            // Delete all revisions + LATEST
            QueryEnhancedRequest allRevs = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(typeKey).build()))
                    .build();
            for (var page : assetTypeTable.query(allRevs)) {
                for (AssetType item : page.items()) {
                    assetTypeTable.deleteItem(Key.builder()
                            .partitionValue(item.getTypeKey())
                            .sortValue(item.getRevisionKey())
                            .build());
                }
            }

            return ResponseUtils.json(200, Collections.emptyMap(), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting asset type: " + e.getMessage(), mapper);
        }
    }

    private boolean isUsedByAnyAsset(String domainId, String assetTypeName) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        for (var page : assetTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (Asset asset : page.items()) {
                if (assetTypeName.equals(asset.getTypeIdentifier())) {
                    return true;
                }
            }
        }
        return false;
    }
}
