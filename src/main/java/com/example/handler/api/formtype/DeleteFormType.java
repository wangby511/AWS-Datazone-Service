package com.example.handler.api.formtype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetType;
import com.example.model.AssetType.FormEntryOutput;
import com.example.model.DataProduct;
import com.example.model.FormOutput;
import com.example.model.FormType;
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

public class DeleteFormType implements RouteHandler {

    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteFormType(
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(formTypeTable, assetTypeTable, assetTable, null, membershipTable, userProfileTable, mapper);
    }

    public DeleteFormType(
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.formTypeTable = formTypeTable;
        this.assetTypeTable = assetTypeTable;
        this.assetTable = assetTable;
        this.dataProductTable = dataProductTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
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
            if (FormSchemaValidator.isManagedType(formTypeIdentifier)) {
                return ResponseUtils.conflictError("Cannot delete AWS managed FormType.", mapper);
            }

            String typeKey = IdUtils.buildTypeKey(domainIdentifier, formTypeIdentifier);
            FormType latest = formTypeTable.getItem(Key.builder()
                    .partitionValue(typeKey)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (latest == null) {
                return ResponseUtils.notFoundError("FormType not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, latest.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Guard 1: cannot delete FormType referenced by any AssetType
            if (assetTypeTable != null && isReferencedByAssetType(domainIdentifier, latest.getName())) {
                return ResponseUtils.conflictError(
                        "Cannot delete FormType '" + latest.getName()
                                + "' because it is still referenced by one or more AssetTypes.", mapper);
            }

            // Guard 2: cannot delete FormType currently attached to any Asset
            if (assetTable != null && isReferencedByAsset(domainIdentifier, latest.getName())) {
                return ResponseUtils.conflictError(
                        "Cannot delete FormType '" + latest.getName()
                                + "' because it is still used by one or more Assets.", mapper);
            }

            // Guard 3: cannot delete FormType currently attached to any DataProduct
            if (dataProductTable != null && isReferencedByDataProduct(domainIdentifier, latest.getName())) {
                return ResponseUtils.conflictError(
                        "Cannot delete FormType '" + latest.getName()
                                + "' because it is still used by one or more DataProducts.", mapper);
            }

            // Delete all revisions + LATEST
            QueryEnhancedRequest allRevs = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(typeKey).build()))
                    .build();
            for (var page : formTypeTable.query(allRevs)) {
                for (FormType item : page.items()) {
                    formTypeTable.deleteItem(Key.builder()
                            .partitionValue(item.getTypeKey())
                            .sortValue(item.getRevisionKey())
                            .build());
                }
            }

            return ResponseUtils.json(200, Collections.emptyMap(), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting form type: " + e.getMessage(), mapper);
        }
    }

    private boolean isReferencedByAssetType(String domainId, String formTypeName) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        for (var page : assetTypeTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (AssetType at : page.items()) {
                if (at.getFormsOutput() != null) {
                    for (FormEntryOutput entry : at.getFormsOutput().values()) {
                        if (formTypeName.equals(entry.getTypeName())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean isReferencedByAsset(String domainId, String formTypeName) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        for (var page : assetTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (Asset asset : page.items()) {
                if (asset.getFormsOutput() != null) {
                    for (FormOutput form : asset.getFormsOutput()) {
                        if (formTypeName.equals(form.getTypeName())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean isReferencedByDataProduct(String domainId, String formTypeName) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        var idx = dataProductTable.index(Constants.GSI_BY_DOMAIN);
        if (idx == null) {
            return false;
        }
        var pages = idx.query(req);
        if (pages == null) {
            return false;
        }
        for (var page : pages) {
            for (DataProduct dp : page.items()) {
                if (dp.getFormsOutput() != null) {
                    for (FormOutput form : dp.getFormsOutput()) {
                        if (formTypeName.equals(form.getTypeName())) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }
}
