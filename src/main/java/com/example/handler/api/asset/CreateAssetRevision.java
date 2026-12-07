package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateAssetRevisionRequest;
import com.example.dto.FormInput;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.AssetType;
import com.example.model.Domain;
import com.example.model.FormOutput;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.FilterStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AssetFilterValidator;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.CatalogGovernanceUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class CreateAssetRevision implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final ObjectMapper mapper;

    public CreateAssetRevision(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, projectTable, null, null, null, null, null, null, null, mapper);
    }

    public CreateAssetRevision(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, projectTable, membershipTable, userProfileTable, null, null, null, null, null, mapper);
    }

    public CreateAssetRevision(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, projectTable, membershipTable, userProfileTable,
                assetTypeTable, formTypeTable, glossaryTermTable, null, null, mapper);
    }

    public CreateAssetRevision(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, projectTable, membershipTable, userProfileTable,
                assetTypeTable, formTypeTable, glossaryTermTable, glossaryTable, null, mapper);
    }

    public CreateAssetRevision(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            ObjectMapper mapper) {
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.assetTypeTable = assetTypeTable;
        this.formTypeTable = formTypeTable;
        this.glossaryTermTable = glossaryTermTable;
        this.glossaryTable = glossaryTable;
        this.assetFilterTable = assetFilterTable;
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
            if (!identifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid asset identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateAssetRevisionRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateAssetRevisionRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing asset name.", mapper);
            }

            List<FormOutput> formsOutput = null;
            if (reqBody.getFormsInput() != null) {
                formsOutput = new ArrayList<>();
                for (FormInput form : reqBody.getFormsInput()) {
                    if (form.getFormName() == null || form.getFormName().isBlank()
                            || form.getTypeIdentifier() == null || form.getTypeIdentifier().isBlank()) {
                        return ResponseUtils.validationError(
                                "Each entry in formsInput requires non-blank formName and typeIdentifier.", mapper);
                    }
                    String formTypeRev = (form.getTypeRevision() != null && !form.getTypeRevision().isBlank())
                            ? form.getTypeRevision()
                            : Constants.DEFAULT_TYPE_REVISION;
                    formsOutput.add(FormOutput.builder()
                            .formName(form.getFormName())
                            .typeName(form.getTypeIdentifier())
                            .typeRevision(formTypeRev)
                            .content(form.getContent())
                            .build());
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create asset revision when domain status is " + domain.getStatus() + ".", mapper);
            }

            Asset latest = assetTable.getItem(Key.builder()
                    .partitionValue(identifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (latest == null || !domainIdentifier.equals(latest.getDomainId())) {
                return ResponseUtils.notFoundError("Asset not found in this domain.", mapper);
            }

            Project owningProject = projectTable.getItem(Key.builder().partitionValue(latest.getOwningProjectId()).build());
            if (owningProject == null || owningProject.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError("Owning project is not active.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, latest.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            int currentRev = Integer.parseInt(latest.getRevision());
            String nextRevision = String.valueOf(currentRev + 1);
            String now = Instant.now().toString();
            String typeRevision = (reqBody.getTypeRevision() != null && !reqBody.getTypeRevision().isBlank())
                    ? reqBody.getTypeRevision()
                    : latest.getTypeRevision();

            if (reqBody.getFormsInput() != null || (reqBody.getTypeRevision() != null && !reqBody.getTypeRevision().isBlank())) {
                List<FormInput> effectiveForms = reqBody.getFormsInput();
                if (effectiveForms == null && latest.getFormsOutput() != null) {
                    effectiveForms = new ArrayList<>();
                    for (FormOutput fo : latest.getFormsOutput()) {
                        FormInput fi = new FormInput();
                        fi.setFormName(fo.getFormName());
                        fi.setTypeIdentifier(fo.getTypeName());
                        fi.setTypeRevision(fo.getTypeRevision());
                        fi.setContent(fo.getContent());
                        effectiveForms.add(fi);
                    }
                }
                CatalogGovernanceUtils.AssetValidationResult validation = CatalogGovernanceUtils.validateAssetTypeAndForms(
                        domainIdentifier, latest.getTypeIdentifier(), typeRevision,
                        effectiveForms, assetTypeTable, formTypeTable, mapper);
                if (validation.error() != null) {
                    return validation.error();
                }
                typeRevision = validation.resolvedTypeRevision();
                if (formsOutput != null && !validation.resolvedFormRevisions().isEmpty()) {
                    for (FormOutput fo : formsOutput) {
                        String resolvedRev = validation.resolvedFormRevisions().get(fo.getFormName());
                        if (resolvedRev != null) {
                            fo.setTypeRevision(resolvedRev);
                        }
                    }
                }
            }
            if (reqBody.getGlossaryTerms() != null) {
                APIGatewayProxyResponseEvent termErr = CatalogGovernanceUtils.validateGlossaryTerms(
                        domainIdentifier, reqBody.getGlossaryTerms(), glossaryTermTable, glossaryTable, mapper);
                if (termErr != null) {
                    return termErr;
                }
            }

            Asset updatedBase = latest.toBuilder()
                    .revision(nextRevision)
                    .name(reqBody.getName())
                    .description(reqBody.getDescription() != null ? reqBody.getDescription() : latest.getDescription())
                    .typeRevision(typeRevision)
                    .formsOutput(formsOutput != null ? formsOutput : latest.getFormsOutput())
                    .glossaryTerms(reqBody.getGlossaryTerms() != null ? reqBody.getGlossaryTerms() : latest.getGlossaryTerms())
                    .createdAt(now)
                    .createdBy(CallerContextUtils.resolveCallerId(request))
                    .build();

            Asset revRecord = updatedBase.toBuilder()
                    .revisionKey(IdUtils.buildAssetRevisionKey(nextRevision))
                    .build();
            Asset latestRecord = updatedBase.toBuilder()
                    .revisionKey(Constants.ASSET_REVISION_LATEST)
                    .build();

            assetTable.putItem(revRecord);
            assetTable.putItem(latestRecord);

            // Re-validate attached AssetFilters when asset schema metadata changes (marks drifted filters INVALID)
            if (assetFilterTable != null && formsOutput != null) {
                revalidateAssetFilters(domainIdentifier, latestRecord);
            }

            return ResponseUtils.json(201, latestRecord, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating asset revision: " + e.getMessage(), mapper);
        }
    }

    private void revalidateAssetFilters(String domainId, Asset updatedAsset) {
        var idx = assetFilterTable.index(Constants.GSI_BY_ASSET);
        if (idx == null) {
            return;
        }
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(updatedAsset.getId()).build()))
                .build();
        var pages = idx.query(req);
        if (pages == null) {
            return;
        }
        for (var page : pages) {
            for (AssetFilter filter : page.items()) {
                if (!domainId.equals(filter.getDomainId())) {
                    continue;
                }
                try {
                    AssetFilterValidator.FilterEvaluation eval = AssetFilterValidator.validateAndEvaluate(
                            filter.getConfiguration(), updatedAsset, mapper);
                    if (filter.getStatus() != FilterStatus.VALID || filter.getErrorMessage() != null) {
                        filter.setStatus(FilterStatus.VALID);
                        filter.setErrorMessage(null);
                        filter.setEffectiveColumnNames(eval.effectiveColumnNames());
                        filter.setEffectiveRowFilter(eval.effectiveRowFilter());
                        assetFilterTable.putItem(filter);
                    }
                } catch (IllegalArgumentException e) {
                    filter.setStatus(FilterStatus.INVALID);
                    filter.setErrorMessage(e.getMessage());
                    assetFilterTable.putItem(filter);
                }
            }
        }
    }
}
