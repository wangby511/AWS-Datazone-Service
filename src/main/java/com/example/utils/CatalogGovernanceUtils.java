package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.FormInput;
import com.example.model.AssetType;
import com.example.model.AssetType.FormEntryOutput;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.StatusEnums.FormTypeStatus;
import com.example.model.StatusEnums.GlossaryStatus;
import com.example.model.StatusEnums.GlossaryTermStatus;
import com.example.model.StatusEnums.GlossaryUsageRestriction;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared cross-entity governance validation helpers for AssetType, FormType schema enforcement,
 * and GlossaryTerm associations across Asset and Project handlers.
 */
public class CatalogGovernanceUtils {

    private CatalogGovernanceUtils() {}

    /**
     * Result of validating an Asset's type and metadata forms: either an error response,
     * or the resolved actual {@code assetTypeRevision} and per-form {@code formRevisions}.
     */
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

    /**
     * Validates an Asset's {@code typeIdentifier}, {@code typeRevision}, and {@code formsInput}
     * against registered {@link AssetType} and {@link FormType} schemas when those tables are configured.
     * Resolves actual revisions when the caller omits {@code typeRevision}.
     */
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

        // 1. Validate AssetType (custom AssetTypes must exist; built-in amazon.datazone.* types are allowed directly)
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

        // 2. Enforce required forms declared on the AssetType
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

        // 3. Validate each supplied FormInput against its registered FormType Smithy schema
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

    /**
     * Validates that every GlossaryTerm ID referenced by an Asset or Project exists in the domain,
     * has status {@code ENABLED}, and its parent Glossary (when {@code glossaryTable} is supplied) is {@code ENABLED}.
     */
    public static APIGatewayProxyResponseEvent validateGlossaryTerms(
            String domainId,
            List<String> glossaryTerms,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            ObjectMapper mapper) {
        if (glossaryTermTable == null || glossaryTerms == null || glossaryTerms.isEmpty()) {
            return null;
        }
        for (String termId : glossaryTerms) {
            if (termId == null || termId.isBlank()) {
                return ResponseUtils.validationError("glossaryTerms cannot contain blank term IDs.", mapper);
            }
            GlossaryTerm term = glossaryTermTable.getItem(Key.builder().partitionValue(termId).build());
            if (term == null || !domainId.equals(term.getDomainId())) {
                return ResponseUtils.notFoundError(
                        "Glossary term '" + termId + "' not found in this domain.", mapper);
            }
            if (term.getStatus() != GlossaryTermStatus.ENABLED) {
                return ResponseUtils.conflictError(
                        "Glossary term '" + termId + "' is " + term.getStatus() + " and cannot be associated.", mapper);
            }
            if (glossaryTable != null && term.getGlossaryId() != null) {
                Glossary parent = glossaryTable.getItem(Key.builder().partitionValue(term.getGlossaryId()).build());
                if (parent == null || !domainId.equals(parent.getDomainId())) {
                    return ResponseUtils.notFoundError(
                            "Parent glossary for term '" + termId + "' not found in this domain.", mapper);
                }
                if (parent.getStatus() != GlossaryStatus.ENABLED) {
                    return ResponseUtils.conflictError(
                            "Glossary term '" + termId + "' belongs to a " + parent.getStatus()
                                    + " glossary and cannot be associated.", mapper);
                }
            }
        }
        return null;
    }

    /**
     * Validates {@code usageRestrictions} entries against AWS DataZone {@link GlossaryUsageRestriction}.
     */
    public static APIGatewayProxyResponseEvent validateUsageRestrictions(
            List<String> usageRestrictions,
            ObjectMapper mapper) {
        if (usageRestrictions == null) {
            return null;
        }
        for (String r : usageRestrictions) {
            if (r == null || r.isBlank()) {
                return ResponseUtils.validationError("usageRestrictions cannot contain blank values.", mapper);
            }
            try {
                GlossaryUsageRestriction.valueOf(r);
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError(
                        "Invalid usageRestriction: '" + r + "'. Expected: ASSET_GOVERNED_TERMS.", mapper);
            }
        }
        return null;
    }
}
