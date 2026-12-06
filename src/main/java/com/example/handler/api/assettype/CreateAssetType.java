package com.example.handler.api.assettype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateAssetTypeRequest;
import com.example.dto.CreateAssetTypeRequest.FormEntryInput;
import com.example.handler.api.RouteHandler;
import com.example.model.AssetType;
import com.example.model.AssetType.FormEntryOutput;
import com.example.model.Domain;
import com.example.model.FormType;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.FormTypeStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.FormSchemaValidator;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

public class CreateAssetType implements RouteHandler {

    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateAssetType(
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.assetTypeTable = assetTypeTable;
        this.formTypeTable = formTypeTable;
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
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

            CreateAssetTypeRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateAssetTypeRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing asset type name.", mapper);
            }
            String name = reqBody.getName().trim();
            if (!name.matches(Constants.TYPE_NAME_REGEX)) {
                return ResponseUtils.validationError("Invalid asset type name format.", mapper);
            }
            if (FormSchemaValidator.isManagedType(name)) {
                return ResponseUtils.validationError("AssetType name cannot use reserved prefix 'amazon.datazone.'.", mapper);
            }
            if (reqBody.getOwningProjectIdentifier() == null || reqBody.getOwningProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing owningProjectIdentifier.", mapper);
            }
            if (!reqBody.getOwningProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid owningProjectIdentifier format.", mapper);
            }
            if (reqBody.getFormsInput() == null) {
                return ResponseUtils.validationError("Missing formsInput map (may be empty {}).", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create asset type when domain status is " + domain.getStatus() + ".", mapper);
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getOwningProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Owning project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create asset type when owning project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getOwningProjectIdentifier(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Validate each FormEntryInput references an existing & ENABLED FormType
            Map<String, FormEntryOutput> formsOutput = new LinkedHashMap<>();
            for (Map.Entry<String, FormEntryInput> entry : reqBody.getFormsInput().entrySet()) {
                String formName = entry.getKey();
                FormEntryInput formInput = entry.getValue();
                if (formName == null || formName.isBlank()
                        || formInput == null
                        || formInput.getTypeIdentifier() == null || formInput.getTypeIdentifier().isBlank()) {
                    return ResponseUtils.validationError(
                            "Each entry in formsInput must have a non-blank formName and typeIdentifier.", mapper);
                }
                String ftId = formInput.getTypeIdentifier().trim();
                String ftRev = (formInput.getTypeRevision() != null && !formInput.getTypeRevision().isBlank())
                        ? formInput.getTypeRevision().trim()
                        : null;
                if (ftRev != null && !ftRev.matches(Constants.POSITIVE_INTEGER_REGEX)) {
                    return ResponseUtils.validationError("Invalid typeRevision for form '" + formName + "'.", mapper);
                }

                String resolvedRev;
                if (FormSchemaValidator.isManagedType(ftId)) {
                    resolvedRev = (ftRev != null) ? ftRev : Constants.DEFAULT_TYPE_REVISION;
                } else {
                    String ftKey = IdUtils.buildTypeKey(domainIdentifier, ftId);
                    String ftSortKey = (ftRev != null)
                            ? IdUtils.buildAssetRevisionKey(ftRev)
                            : Constants.ASSET_REVISION_LATEST;
                    FormType ft = formTypeTable.getItem(Key.builder()
                            .partitionValue(ftKey)
                            .sortValue(ftSortKey)
                            .build());
                    if (ft == null) {
                        return ResponseUtils.notFoundError(
                                "Referenced FormType '" + ftId + "' not found in this domain.", mapper);
                    }
                    if (ft.getStatus() == FormTypeStatus.DISABLED) {
                        return ResponseUtils.conflictError(
                                "Referenced FormType '" + ftId + "' is DISABLED and cannot be attached to an AssetType.", mapper);
                    }
                    resolvedRev = ft.getRevision();
                }

                formsOutput.put(formName, FormEntryOutput.builder()
                        .typeName(ftId)
                        .typeRevision(resolvedRev)
                        .required(Boolean.TRUE.equals(formInput.getRequired()))
                        .build());
            }

            // Revisioning: same name owned by same project increments revision; cross-project -> 409
            String typeKey = IdUtils.buildTypeKey(domainIdentifier, name);
            AssetType existingLatest = assetTypeTable.getItem(Key.builder()
                    .partitionValue(typeKey)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());

            String nextRevision = "1";
            String createdAt = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            String createdBy = caller;
            if (existingLatest != null) {
                if (!reqBody.getOwningProjectIdentifier().equals(existingLatest.getOwningProjectId())) {
                    return ResponseUtils.conflictError(
                            "AssetType '" + name + "' is already owned by another project in this domain.", mapper);
                }
                nextRevision = String.valueOf(Integer.parseInt(existingLatest.getRevision()) + 1);
                createdAt = existingLatest.getCreatedAt();
                createdBy = existingLatest.getCreatedBy();
            }

            String now = Instant.now().toString();
            AssetType base = AssetType.builder()
                    .typeKey(typeKey)
                    .name(name)
                    .revision(nextRevision)
                    .domainId(domainIdentifier)
                    .owningProjectId(reqBody.getOwningProjectIdentifier())
                    .originDomainId(domainIdentifier)
                    .originProjectId(reqBody.getOwningProjectIdentifier())
                    .description(reqBody.getDescription())
                    .formsOutput(formsOutput)
                    .createdAt(createdAt)
                    .createdBy(createdBy)
                    .updatedAt(now)
                    .updatedBy(caller)
                    .build();

            AssetType revRecord = base.toBuilder().revisionKey(IdUtils.buildAssetRevisionKey(nextRevision)).build();
            AssetType latestRecord = base.toBuilder().revisionKey(Constants.ASSET_REVISION_LATEST).build();

            assetTypeTable.putItem(revRecord);
            assetTypeTable.putItem(latestRecord);

            return ResponseUtils.json(201, latestRecord, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating asset type: " + e.getMessage(), mapper);
        }
    }
}
