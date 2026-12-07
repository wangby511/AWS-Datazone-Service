package com.example.handler.api.dataproduct;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateDataProductRequest.DataProductItemInput;
import com.example.dto.CreateDataProductRevisionRequest;
import com.example.dto.FormInput;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.model.DataProduct.DataProductItem;
import com.example.model.Domain;
import com.example.model.FormOutput;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DataProductItemType;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class CreateDataProductRevision implements RouteHandler {

    private final DynamoDbTable<DataProduct> dataProductTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateDataProductRevision(
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.dataProductTable = dataProductTable;
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.formTypeTable = formTypeTable;
        this.glossaryTermTable = glossaryTermTable;
        this.glossaryTable = glossaryTable;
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
            if (!identifier.matches(Constants.DATA_PRODUCT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid data product identifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateDataProductRevisionRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateDataProductRevisionRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing data product name.", mapper);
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
                        "Cannot create data product revision when domain status is " + domain.getStatus() + ".", mapper);
            }

            DataProduct latest = dataProductTable.getItem(Key.builder()
                    .partitionValue(identifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (latest == null || !domainIdentifier.equals(latest.getDomainId())) {
                return ResponseUtils.notFoundError("Data product not found in this domain.", mapper);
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

            String newName = reqBody.getName().trim();
            if (!newName.equalsIgnoreCase(latest.getName()) && dataProductNameExists(domainIdentifier, newName, identifier)) {
                return ResponseUtils.conflictError(
                        "A data product with name '" + newName + "' already exists in this domain.", mapper);
            }

            if (reqBody.getFormsInput() != null) {
                CatalogGovernanceUtils.AssetValidationResult formValidation = CatalogGovernanceUtils.validateAssetTypeAndForms(
                        domainIdentifier, null, null, reqBody.getFormsInput(), null, formTypeTable, mapper);
                if (formValidation.error() != null) {
                    return formValidation.error();
                }
                if (formsOutput != null && !formValidation.resolvedFormRevisions().isEmpty()) {
                    for (FormOutput fo : formsOutput) {
                        String resolvedRev = formValidation.resolvedFormRevisions().get(fo.getFormName());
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

            List<DataProductItem> resolvedItems = latest.getItems();
            if (reqBody.getItems() != null) {
                resolvedItems = new ArrayList<>();
                APIGatewayProxyResponseEvent itemErr = validateAndResolveItems(
                        domainIdentifier, latest.getOwningProjectId(), reqBody.getItems(), resolvedItems);
                if (itemErr != null) {
                    return itemErr;
                }
            }

            int currentRev = Integer.parseInt(latest.getRevision());
            String nextRevision = String.valueOf(currentRev + 1);
            String now = Instant.now().toString();

            DataProduct updatedBase = latest.toBuilder()
                    .revision(nextRevision)
                    .name(newName)
                    .description(reqBody.getDescription() != null ? reqBody.getDescription() : latest.getDescription())
                    .items(resolvedItems)
                    .formsOutput(formsOutput != null ? formsOutput : latest.getFormsOutput())
                    .glossaryTerms(reqBody.getGlossaryTerms() != null ? reqBody.getGlossaryTerms() : latest.getGlossaryTerms())
                    .createdAt(now)
                    .createdBy(CallerContextUtils.resolveCallerId(request))
                    .build();

            DataProduct revRecord = updatedBase.toBuilder().revisionKey(IdUtils.buildAssetRevisionKey(nextRevision)).build();
            DataProduct latestRecord = updatedBase.toBuilder().revisionKey(Constants.ASSET_REVISION_LATEST).build();

            dataProductTable.putItem(revRecord);
            dataProductTable.putItem(latestRecord);

            return ResponseUtils.json(201, latestRecord, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating data product revision: " + e.getMessage(), mapper);
        }
    }

    private APIGatewayProxyResponseEvent validateAndResolveItems(
            String domainId,
            String owningProjectId,
            List<DataProductItemInput> itemInputs,
            List<DataProductItem> outItems) {
        Set<String> seenIds = new HashSet<>();
        for (DataProductItemInput item : itemInputs) {
            if (item == null || item.getIdentifier() == null || item.getIdentifier().isBlank()) {
                return ResponseUtils.validationError("Each item requires a non-blank identifier.", mapper);
            }
            if (!item.getIdentifier().matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid item identifier format: " + item.getIdentifier(), mapper);
            }
            DataProductItemType itemType = DataProductItemType.ASSET;
            if (item.getItemType() != null && !item.getItemType().isBlank()) {
                try {
                    itemType = DataProductItemType.valueOf(item.getItemType());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid itemType: " + item.getItemType(), mapper);
                }
            }
            if (!seenIds.add(item.getIdentifier())) {
                return ResponseUtils.validationError("Duplicate item identifier '" + item.getIdentifier() + "' in data product.", mapper);
            }
            if (item.getRevision() != null && !item.getRevision().isBlank()
                    && !item.getRevision().matches(Constants.POSITIVE_INTEGER_REGEX)) {
                return ResponseUtils.validationError("Invalid item revision format: " + item.getRevision(), mapper);
            }

            String sortKey = (item.getRevision() != null && !item.getRevision().isBlank())
                    ? IdUtils.buildAssetRevisionKey(item.getRevision())
                    : Constants.ASSET_REVISION_LATEST;
            Asset asset = assetTable.getItem(Key.builder()
                    .partitionValue(item.getIdentifier())
                    .sortValue(sortKey)
                    .build());
            if (asset == null || !domainId.equals(asset.getDomainId())) {
                return ResponseUtils.notFoundError(
                        "Packaged asset '" + item.getIdentifier() + "' not found in this domain.", mapper);
            }
            if (!owningProjectId.equals(asset.getOwningProjectId())) {
                return ResponseUtils.conflictError(
                        "Packaged asset '" + item.getIdentifier() + "' must belong to the same owning project as the data product.",
                        mapper);
            }
            APIGatewayProxyResponseEvent itemTermErr = CatalogGovernanceUtils.validateGlossaryTerms(
                    domainId, item.getGlossaryTerms(), glossaryTermTable, glossaryTable, mapper);
            if (itemTermErr != null) {
                return itemTermErr;
            }
            outItems.add(DataProductItem.builder()
                    .itemType(itemType)
                    .identifier(asset.getId())
                    .revision(asset.getRevision())
                    .glossaryTerms(item.getGlossaryTerms())
                    .build());
        }
        return null;
    }

    private boolean dataProductNameExists(String domainId, String name, String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        for (var page : dataProductTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (DataProduct dp : page.items()) {
                if (name.equalsIgnoreCase(dp.getName()) && !excludeId.equals(dp.getId())) {
                    return true;
                }
            }
        }
        return false;
    }
}
