package com.example.handler.api.formtype;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateFormTypeRequest;
import com.example.handler.api.RouteHandler;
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
import java.util.Map;

public class CreateFormType implements RouteHandler {

    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateFormType(
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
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

            CreateFormTypeRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateFormTypeRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing form type name.", mapper);
            }
            String name = reqBody.getName().trim();
            if (!name.matches(Constants.TYPE_NAME_REGEX)) {
                return ResponseUtils.validationError("Invalid form type name format.", mapper);
            }
            if (FormSchemaValidator.isManagedType(name)) {
                return ResponseUtils.validationError("FormType name cannot use reserved prefix 'amazon.datazone.'.", mapper);
            }
            if (reqBody.getOwningProjectIdentifier() == null || reqBody.getOwningProjectIdentifier().isBlank()) {
                return ResponseUtils.validationError("Missing owningProjectIdentifier.", mapper);
            }
            if (!reqBody.getOwningProjectIdentifier().matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid owningProjectIdentifier format.", mapper);
            }
            if (reqBody.getModel() == null || reqBody.getModel().getSmithy() == null
                    || reqBody.getModel().getSmithy().isBlank()) {
                return ResponseUtils.validationError("Missing model.smithy schema definition.", mapper);
            }

            // Parse and validate Smithy DSL schema
            try {
                FormSchemaValidator.parseAndValidateSmithy(reqBody.getModel().getSmithy(), name);
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError(e.getMessage(), mapper);
            }

            FormTypeStatus status = FormTypeStatus.ENABLED;
            if (reqBody.getStatus() != null && !reqBody.getStatus().isBlank()) {
                try {
                    status = FormTypeStatus.valueOf(reqBody.getStatus());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid status: " + reqBody.getStatus(), mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create form type when domain status is " + domain.getStatus() + ".", mapper);
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(reqBody.getOwningProjectIdentifier()).build());
            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Owning project not found in this domain.", mapper);
            }
            if (project.getProjectStatus() != ProjectStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create form type when owning project status is " + project.getProjectStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, reqBody.getOwningProjectIdentifier(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            // Revisioning: same name owned by the same project creates next revision; another project -> 409
            String typeKey = IdUtils.buildTypeKey(domainIdentifier, name);
            FormType existingLatest = formTypeTable.getItem(Key.builder()
                    .partitionValue(typeKey)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());

            String nextRevision = "1";
            if (existingLatest != null) {
                if (!reqBody.getOwningProjectIdentifier().equals(existingLatest.getOwningProjectId())) {
                    return ResponseUtils.conflictError(
                            "FormType '" + name + "' is already owned by another project in this domain.", mapper);
                }
                nextRevision = String.valueOf(Integer.parseInt(existingLatest.getRevision()) + 1);
            }

            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            FormType base = FormType.builder()
                    .typeKey(typeKey)
                    .name(name)
                    .revision(nextRevision)
                    .domainId(domainIdentifier)
                    .owningProjectId(reqBody.getOwningProjectIdentifier())
                    .originDomainId(domainIdentifier)
                    .originProjectId(reqBody.getOwningProjectIdentifier())
                    .description(reqBody.getDescription())
                    .model(reqBody.getModel())
                    .status(status)
                    .createdAt(now)
                    .createdBy(caller)
                    .build();

            FormType revRecord = base.toBuilder().revisionKey(IdUtils.buildAssetRevisionKey(nextRevision)).build();
            FormType latestRecord = base.toBuilder().revisionKey(Constants.ASSET_REVISION_LATEST).build();

            formTypeTable.putItem(revRecord);
            formTypeTable.putItem(latestRecord);

            return ResponseUtils.json(201, latestRecord, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating form type: " + e.getMessage(), mapper);
        }
    }
}
