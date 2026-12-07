package com.example.handler.api.assetfilter;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateAssetFilterRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.FilterStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.UserProfile;
import com.example.utils.AssetFilterValidator;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.time.Instant;
import java.util.Map;

public class CreateAssetFilter implements RouteHandler {

    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateAssetFilter(
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(assetFilterTable, assetTable, domainTable, null, membershipTable, userProfileTable, mapper);
    }

    public CreateAssetFilter(
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.assetFilterTable = assetFilterTable;
        this.assetTable = assetTable;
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
            String assetIdentifier = (pathParams != null) ? pathParams.get("assetIdentifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || assetIdentifier == null || assetIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!assetIdentifier.matches(Constants.ASSET_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid assetIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateAssetFilterRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateAssetFilterRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing asset filter name.", mapper);
            }
            if (reqBody.getConfiguration() == null) {
                return ResponseUtils.validationError("Missing configuration.", mapper);
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create asset filter when domain status is " + domain.getStatus() + ".", mapper);
            }

            Asset asset = assetTable.getItem(Key.builder()
                    .partitionValue(assetIdentifier)
                    .sortValue(Constants.ASSET_REVISION_LATEST)
                    .build());
            if (asset == null || !domainIdentifier.equals(asset.getDomainId())) {
                return ResponseUtils.notFoundError("Asset not found in this domain.", mapper);
            }

            if (projectTable != null) {
                Project owningProject = projectTable.getItem(Key.builder().partitionValue(asset.getOwningProjectId()).build());
                if (owningProject == null || owningProject.getProjectStatus() != ProjectStatus.ACTIVE) {
                    return ResponseUtils.conflictError("Owning project is not active.", mapper);
                }
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, asset.getOwningProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            String name = reqBody.getName().trim();
            if (filterNameExistsForAsset(assetIdentifier, name, null)) {
                return ResponseUtils.conflictError(
                        "An asset filter with name '" + name + "' already exists for this asset.", mapper);
            }

            AssetFilterValidator.FilterEvaluation eval;
            try {
                eval = AssetFilterValidator.validateAndEvaluate(reqBody.getConfiguration(), asset, mapper);
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError(e.getMessage(), mapper);
            }

            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            AssetFilter filter = AssetFilter.builder()
                    .id(IdUtils.generateAssetFilterId())
                    .domainId(domainIdentifier)
                    .assetId(assetIdentifier)
                    .name(name)
                    .description(reqBody.getDescription())
                    .configuration(reqBody.getConfiguration())
                    .effectiveColumnNames(eval.effectiveColumnNames())
                    .effectiveRowFilter(eval.effectiveRowFilter())
                    .status(FilterStatus.VALID)
                    .createdAt(now)
                    .createdBy(caller)
                    .build();

            assetFilterTable.putItem(filter);
            return ResponseUtils.json(201, filter, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating asset filter: " + e.getMessage(), mapper);
        }
    }

    private boolean filterNameExistsForAsset(String assetId, String name, String excludeId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(assetId).build()))
                .build();
        for (var page : assetFilterTable.index(Constants.GSI_BY_ASSET).query(req)) {
            for (AssetFilter f : page.items()) {
                if (name.equalsIgnoreCase(f.getName()) && (excludeId == null || !excludeId.equals(f.getId()))) {
                    return true;
                }
            }
        }
        return false;
    }
}
