package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateAssetRequest;
import com.example.dto.FormInput;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetType;
import com.example.model.Domain;
import com.example.model.FormOutput;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Project;
import com.example.model.ProjectMembership;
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
import java.util.List;
import java.util.Map;

public class CreateAsset implements RouteHandler {

    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final ObjectMapper mapper;

    public CreateAsset(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, projectTable, null, null, null, null, null, null, mapper);
    }

    public CreateAsset(
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(assetTable, domainTable, projectTable, membershipTable, userProfileTable, null, null, null, null, mapper);
    }

    public CreateAsset(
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
                assetTypeTable, formTypeTable, glossaryTermTable, null, mapper);
    }

    public CreateAsset(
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
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.assetTypeTable = assetTypeTable;
        this.formTypeTable = formTypeTable;
        this.glossaryTermTable = glossaryTermTable;
        this.glossaryTable = glossaryTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateAssetRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateAssetRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing asset name.", mapper);
            }
            if (reqBody.getOwningProjectIdentifier() == null || reqBody.getOwningProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing owningProjectIdentifier.", mapper);
            }
            if (!reqBody.getOwningProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid owningProjectIdentifier format.", mapper);
            }
            if (reqBody.getTypeIdentifier() == null || reqBody.getTypeIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing typeIdentifier.", mapper);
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

            // Cross-resource check 1: parent Domain exists & AVAILABLE
            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create asset when domain status is " + domain.getStatus() + ".", mapper);
            }

            // Cross-resource check 2: owning Project exists in this Domain & ACTIVE
            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getOwningProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Owning project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create asset when owning project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getOwningProjectIdentifier(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Cross-resource check 2b: AssetType, FormType Smithy schema validation & GlossaryTerm validation
            CatalogGovernanceUtils.AssetValidationResult validation = CatalogGovernanceUtils.validateAssetTypeAndForms(
                    domainIdentifier, reqBody.getTypeIdentifier(), reqBody.getTypeRevision(),
                    reqBody.getFormsInput(), assetTypeTable, formTypeTable, mapper);
            if (validation.error() != null) {
                return validation.error();
            }
            APIGatewayProxyResponseEvent termErr = CatalogGovernanceUtils.validateGlossaryTerms(
                    domainIdentifier, reqBody.getGlossaryTerms(), glossaryTermTable, glossaryTable, mapper);
            if (termErr != null) {
                return termErr;
            }

            // Apply resolved FormType revisions when caller omitted form.typeRevision
            if (formsOutput != null && !validation.resolvedFormRevisions().isEmpty()) {
                for (FormOutput fo : formsOutput) {
                    String resolvedRev = validation.resolvedFormRevisions().get(fo.getFormName());
                    if (resolvedRev != null) {
                        fo.setTypeRevision(resolvedRev);
                    }
                }
            }

            // Cross-resource check 3: externalIdentifier uniqueness within Domain (if provided)
            String externalIdKey = IdUtils.buildExternalIdKey(domainIdentifier, reqBody.getExternalIdentifier());
            if (externalIdKey != null && externalIdentifierExists(externalIdKey)) {
                return ResponseUtils.conflictError(
                        "An asset with externalIdentifier '" + reqBody.getExternalIdentifier() + "' already exists in this domain.",
                        mapper);
            }

            String assetId = IdUtils.generateAssetId();
            String now = Instant.now().toString();
            String initialRevision = "1";
            String typeRevision = validation.resolvedTypeRevision();

            String caller = CallerContextUtils.resolveCallerId(request);
            Asset baseAsset = Asset.builder()
                    .id(assetId)
                    .revision(initialRevision)
                    .domainId(domainIdentifier)
                    .owningProjectId(reqBody.getOwningProjectIdentifier())
                    .externalIdentifier(reqBody.getExternalIdentifier())
                    .externalIdKey(externalIdKey)
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .typeIdentifier(reqBody.getTypeIdentifier())
                    .typeRevision(typeRevision)
                    .formsOutput(formsOutput)
                    .glossaryTerms(reqBody.getGlossaryTerms())
                    .createdAt(now)
                    .createdBy(caller)
                    .firstRevisionCreatedAt(now)
                    .firstRevisionCreatedBy(caller)
                    .build();

            // Persist immutable revision 1 and LATEST pointer snapshot
            Asset rev1Record = baseAsset.toBuilder()
                    .revisionKey(IdUtils.buildAssetRevisionKey(initialRevision))
                    .build();
            Asset latestRecord = baseAsset.toBuilder()
                    .revisionKey(Constants.ASSET_REVISION_LATEST)
                    .build();

            assetTable.putItem(rev1Record);
            assetTable.putItem(latestRecord);

            return ResponseUtils.json(201, latestRecord, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating asset: " + e.getMessage(), mapper);
        }
    }

    private boolean externalIdentifierExists(String externalIdKey) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(
                        Key.builder()
                                .partitionValue(externalIdKey)
                                .sortValue(Constants.ASSET_REVISION_LATEST)
                                .build()))
                .limit(1)
                .build();
        var iter = assetTable.index(Constants.GSI_BY_EXTERNAL_ID).query(queryReq).iterator();
        return iter.hasNext() && !iter.next().items().isEmpty();
    }
}
