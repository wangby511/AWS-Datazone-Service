package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.FormInput;
import com.example.model.AssetType;
import com.example.model.AssetType.FormEntryOutput;
import com.example.model.FormType;
import com.example.model.StatusEnums.FormTypeStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared cross-entity governance validation helpers for AssetType and FormType schema enforcement.
 */
public class CatalogGovernanceUtils {

    private CatalogGovernanceUtils() {}

    public record AssetValidationResult(
            APIGatewayProxyResponseEvent error,
            String resolvedTypeRevision,
            Map<String, String> resolvedFormRevisions) {

        public static AssetValidationResult fail(APIGatewayProxyResponseEvent error) {
            return new AssetValidationResult(error, null, Map.of());
        }

        public static AssetValidationResult ok(String typeRevision, Map<String, String> formRevisions) {
            return new AssetValidationResult(null, typeRevision, formRevisions);
        }
    }

    public static AssetValidationResult validateAssetTypeAndForms(
            String domainId,
            String typeIdentifier,
            String requestedTypeRevision,
            List<FormInput> formsInput,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<FormType> formTypeTable,
            ObjectMapper mapper) {
        String defaultTypeRev = (requestedTypeRevision != null && !requestedTypeRevision.isBlank())
                ? requestedTypeRevision
                : Constants.DEFAULT_TYPE_REVISION;
        if (assetTypeTable == null && formTypeTable == null) {
            return AssetValidationResult.ok(defaultTypeRev, Map.of());
        }

        AssetType assetType = null;
        String resolvedAssetTypeRev = defaultTypeRev;
        if (assetTypeTable != null && typeIdentifier != null && !typeIdentifier.isBlank()) {
            String typeKey = IdUtils.buildTypeKey(domainId, typeIdentifier);
            String revKey = (requestedTypeRevision != null && !requestedTypeRevision.isBlank())
                    ? IdUtils.buildAssetRevisionKey(requestedTypeRevision)
                    : Constants.ASSET_REVISION_LATEST;
            assetType = assetTypeTable.getItem(Key.builder().partitionValue(typeKey).sortValue(revKey).build());
            if (assetType == null && !FormSchemaValidator.isManagedType(typeIdentifier)) {
                return AssetValidationResult.fail(ResponseUtils.notFoundError(
                        "AssetType '" + typeIdentifier + "' not found in this domain.", mapper));
            }
            if (assetType != null && assetType.getRevision() != null) {
                resolvedAssetTypeRev = assetType.getRevision();
            }
        }

        Map<String, FormInput> suppliedByName = new HashMap<>();
        if (formsInput != null) {
            for (FormInput f : formsInput) {
                if (suppliedByName.containsKey(f.getFormName())) {
                    return AssetValidationResult.fail(ResponseUtils.validationError(
                            "Duplicate formName '" + f.getFormName() + "' in formsInput.", mapper));
                }
                suppliedByName.put(f.getFormName(), f);
            }
        }

        Map<String, FormEntryOutput> assetTypeForms = (assetType != null && assetType.getFormsOutput() != null)
                ? assetType.getFormsOutput()
                : Map.of();
        for (Map.Entry<String, FormEntryOutput> entry : assetTypeForms.entrySet()) {
            String formName = entry.getKey();
            FormEntryOutput spec = entry.getValue();
            FormInput supplied = suppliedByName.get(formName);
            if (Boolean.TRUE.equals(spec.getRequired()) && supplied == null) {
                return AssetValidationResult.fail(ResponseUtils.validationError(
                        "Missing required metadata form '" + formName + "' for AssetType '"
                                + assetType.getName() + "'.", mapper));
            }
            if (supplied != null && spec.getTypeName() != null
                    && !spec.getTypeName().equals(supplied.getTypeIdentifier())) {
                return AssetValidationResult.fail(ResponseUtils.validationError(
                        "Form '" + formName + "' expects typeIdentifier '" + spec.getTypeName()
                                + "', got '" + supplied.getTypeIdentifier() + "'.", mapper));
            }
        }

        Map<String, String> resolvedFormRevisions = new HashMap<>();
        if (formTypeTable != null && formsInput != null) {
            for (FormInput form : formsInput) {
                String formTypeName = form.getTypeIdentifier();
                FormEntryOutput declaredSpec = assetTypeForms.get(form.getFormName());
                String effectiveRev = (form.getTypeRevision() != null && !form.getTypeRevision().isBlank())
                        ? form.getTypeRevision()
                        : (declaredSpec != null && declaredSpec.getTypeRevision() != null
                                ? declaredSpec.getTypeRevision()
                                : null);

                if (FormSchemaValidator.isManagedType(formTypeName)) {
                    resolvedFormRevisions.put(form.getFormName(),
                            effectiveRev != null ? effectiveRev : Constants.DEFAULT_TYPE_REVISION);
                    continue;
                }

                String formTypeKey = IdUtils.buildTypeKey(domainId, formTypeName);
                String formRevKey = (effectiveRev != null)
                        ? IdUtils.buildAssetRevisionKey(effectiveRev)
                        : Constants.ASSET_REVISION_LATEST;
                FormType formType = formTypeTable.getItem(Key.builder()
                        .partitionValue(formTypeKey)
                        .sortValue(formRevKey)
                        .build());
                if (formType == null) {
                    return AssetValidationResult.fail(ResponseUtils.notFoundError(
                            "FormType '" + formTypeName + "' not found in this domain.", mapper));
                }
                if (formType.getStatus() == FormTypeStatus.DISABLED) {
                    return AssetValidationResult.fail(ResponseUtils.conflictError(
                            "FormType '" + formTypeName + "' is DISABLED and cannot be attached to an asset.", mapper));
                }
                if (formType.getModel() != null && formType.getModel().getSmithy() != null) {
                    FormSchemaValidator.ParsedFormSchema schema;
                    try {
                        schema = FormSchemaValidator.parseAndValidateSmithy(
                                formType.getModel().getSmithy(), formType.getName());
                    } catch (IllegalArgumentException e) {
                        return AssetValidationResult.fail(ResponseUtils.validationError(
                                "Stored FormType '" + formTypeName + "' schema error: " + e.getMessage(), mapper));
                    }
                    String contentErr = FormSchemaValidator.validateFormContent(
                            form.getFormName(), form.getContent(), schema, mapper);
                    if (contentErr != null) {
                        return AssetValidationResult.fail(ResponseUtils.validationError(contentErr, mapper));
                    }
                }
                resolvedFormRevisions.put(form.getFormName(),
                        formType.getRevision() != null ? formType.getRevision() : Constants.DEFAULT_TYPE_REVISION);
            }
        }

        return AssetValidationResult.ok(resolvedAssetTypeRev, resolvedFormRevisions);
    }
}
