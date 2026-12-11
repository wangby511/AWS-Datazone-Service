package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.SimulatedAssetInput;
import com.example.dto.StartDataSourceRunRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetListingDetails;
import com.example.model.AsyncTaskMessage;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.FormOutput;
import com.example.model.ProjectMembership;
import com.example.model.RunStatisticsForAssets;
import com.example.model.StatusEnums.AsyncTaskType;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceRunType;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnableSetting;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.UserProfile;
import com.example.utils.AsyncTaskPublisher;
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
import java.util.List;
import java.util.Map;

public class StartDataSourceRun implements RouteHandler {

    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final AsyncTaskPublisher asyncTaskPublisher;
    private final ObjectMapper mapper;

    public StartDataSourceRun(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this(dataSourceTable, dataSourceRunTable, assetTable, domainTable, null, null, null, mapper);
    }

    public StartDataSourceRun(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(dataSourceTable, dataSourceRunTable, assetTable, domainTable, membershipTable, userProfileTable, null, mapper);
    }

    public StartDataSourceRun(
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            AsyncTaskPublisher asyncTaskPublisher,
            ObjectMapper mapper) {
        this.dataSourceTable = dataSourceTable;
        this.dataSourceRunTable = dataSourceRunTable;
        this.assetTable = assetTable;
        this.domainTable = domainTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.asyncTaskPublisher = asyncTaskPublisher;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String dataSourceIdentifier = null;
            if (pathParams != null) {
                dataSourceIdentifier = pathParams.get("dataSourceIdentifier");
                if (dataSourceIdentifier == null) {
                    dataSourceIdentifier = pathParams.get("identifier");
                }
            }

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || dataSourceIdentifier == null || dataSourceIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!dataSourceIdentifier.matches(Constants.DATA_SOURCE_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid dataSourceIdentifier format.", mapper);
            }

            StartDataSourceRunRequest reqBody = new StartDataSourceRunRequest();
            if (request.getBody() != null && !request.getBody().isBlank()) {
                try {
                    reqBody = mapper.readValue(request.getBody(), StartDataSourceRunRequest.class);
                } catch (JsonProcessingException e) {
                    return ResponseUtils.validationError("Invalid JSON request body.", mapper);
                }
            }

            if (reqBody.getSimulatedAssets() != null) {
                for (SimulatedAssetInput input : reqBody.getSimulatedAssets()) {
                    if (input.getName() == null || input.getName().isBlank()
                            || input.getExternalIdentifier() == null || input.getExternalIdentifier().isBlank()) {
                        return ResponseUtils.validationError(
                                "Each simulatedAsset requires non-blank name and externalIdentifier.", mapper);
                    }
                    if (input.getReadOnlyForms() != null && CreateDataSource.mapForms(input.getReadOnlyForms()) == null) {
                        return ResponseUtils.validationError(
                                "Each readOnlyForm requires non-blank formName and typeIdentifier.", mapper);
                    }
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot start data source run when domain status is " + domain.getStatus() + ".", mapper);
            }

            DataSource dataSource = dataSourceTable.getItem(Key.builder().partitionValue(dataSourceIdentifier).build());
            if (dataSource == null || !domainIdentifier.equals(dataSource.getDomainId())) {
                return ResponseUtils.notFoundError("Data source not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, dataSource.getProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }
            if (dataSource.getEnableSetting() == EnableSetting.DISABLED) {
                return ResponseUtils.conflictError("Cannot start run for a DISABLED data source.", mapper);
            }
            if (dataSource.getStatus() != DataSourceStatus.READY) {
                return ResponseUtils.conflictError(
                        "Cannot start run when data source status is " + dataSource.getStatus() + ".", mapper);
            }

            String now = Instant.now().toString();
            String configSnapshot = (dataSource.getConfiguration() != null)
                    ? mapper.writeValueAsString(dataSource.getConfiguration())
                    : "{}";

            boolean asyncMode = asyncTaskPublisher != null && asyncTaskPublisher.isAsyncEnabled();
            if (asyncMode) {
                DataSourceRun requestedRun = DataSourceRun.builder()
                        .id(IdUtils.generateDataSourceRunId())
                        .domainId(domainIdentifier)
                        .projectId(dataSource.getProjectId())
                        .dataSourceId(dataSource.getId())
                        .status(DataSourceRunStatus.REQUESTED)
                        .type(DataSourceRunType.PRIORITIZED)
                        .dataSourceConfigurationSnapshot(configSnapshot)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();

                dataSourceRunTable.putItem(requestedRun);

                // Mark DataSource RUNNING while the async worker processes this run
                dataSource.setStatus(DataSourceStatus.RUNNING);
                dataSource.setLastRunStatus(DataSourceRunStatus.REQUESTED);
                dataSource.setUpdatedAt(now);
                dataSourceTable.putItem(dataSource);

                asyncTaskPublisher.publish(AsyncTaskMessage.builder()
                        .taskType(AsyncTaskType.EXECUTE_DATA_SOURCE_RUN)
                        .domainId(domainIdentifier)
                        .resourceId(requestedRun.getId())
                        .secondaryResourceId(dataSource.getId())
                        .projectId(dataSource.getProjectId())
                        .initiatedBy(CallerContextUtils.resolveCallerId(request))
                        .enqueuedAt(now)
                        .simulatedAssets(reqBody.getSimulatedAssets())
                        .build());

                return ResponseUtils.json(200, requestedRun, mapper);
            }

            RunStatisticsForAssets stats = importSimulatedAssets(
                    domainIdentifier, dataSource, reqBody.getSimulatedAssets(), assetTable);
            String stoppedAt = Instant.now().toString();

            DataSourceRun run = DataSourceRun.builder()
                    .id(IdUtils.generateDataSourceRunId())
                    .domainId(domainIdentifier)
                    .projectId(dataSource.getProjectId())
                    .dataSourceId(dataSource.getId())
                    .status(DataSourceRunStatus.SUCCESS)
                    .type(DataSourceRunType.PRIORITIZED)
                    .dataSourceConfigurationSnapshot(configSnapshot)
                    .runStatisticsForAssets(stats)
                    .createdAt(now)
                    .startedAt(now)
                    .stoppedAt(stoppedAt)
                    .updatedAt(stoppedAt)
                    .build();

            dataSourceRunTable.putItem(run);

            // Update DataSource last run metadata
            dataSource.setLastRunAt(stoppedAt);
            dataSource.setLastRunStatus(DataSourceRunStatus.SUCCESS);
            dataSource.setLastRunAssetCount(stats.getAdded() + stats.getUpdated());
            dataSource.setUpdatedAt(stoppedAt);
            dataSourceTable.putItem(dataSource);

            return ResponseUtils.json(200, run, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error starting data source run: " + e.getMessage(), mapper);
        }
    }

    /**
     * Imports or revises assets for a DataSourceRun (shared by synchronous fallback and {@code AsyncControlPlaneWorker}).
     */
    public static RunStatisticsForAssets importSimulatedAssets(
            String domainIdentifier,
            DataSource dataSource,
            List<SimulatedAssetInput> simulatedAssets,
            DynamoDbTable<Asset> assetTable) {
        int added = 0;
        int updated = 0;
        int skipped = 0;

        if (simulatedAssets != null) {
            for (SimulatedAssetInput input : simulatedAssets) {
                String externalIdKey = IdUtils.buildExternalIdKey(domainIdentifier, input.getExternalIdentifier());
                Asset existingLatest = findLatestAssetByExternalId(assetTable, externalIdKey);

                List<FormOutput> readOnlyForms = CreateDataSource.mapForms(input.getReadOnlyForms());
                String assetType = (input.getTypeIdentifier() != null && !input.getTypeIdentifier().isBlank())
                        ? input.getTypeIdentifier()
                        : resolveDefaultAssetType(dataSource.getType());

                if (existingLatest == null) {
                    String now = Instant.now().toString();
                    AssetListingDetails listing = Boolean.TRUE.equals(dataSource.getPublishOnImport())
                            ? AssetListingDetails.builder()
                                    .listingId(IdUtils.generateListingId())
                                    .listingRevision("1")
                                    .listingStatus(ListingStatus.ACTIVE)
                                    .build()
                            : null;

                    Asset baseAsset = Asset.builder()
                            .id(IdUtils.generateAssetId())
                            .revision("1")
                            .domainId(domainIdentifier)
                            .owningProjectId(dataSource.getProjectId())
                            .externalIdentifier(input.getExternalIdentifier())
                            .externalIdKey(externalIdKey)
                            .name(input.getName())
                            .description(input.getDescription())
                            .typeIdentifier(assetType)
                            .typeRevision(Constants.DEFAULT_TYPE_REVISION)
                            .formsOutput(dataSource.getAssetFormsOutput())
                            .readOnlyFormsOutput(readOnlyForms)
                            .listing(listing)
                            .listingId(listing != null ? listing.getListingId() : null)
                            .createdAt(now)
                            .createdBy("DATA_SOURCE:" + dataSource.getId())
                            .firstRevisionCreatedAt(now)
                            .firstRevisionCreatedBy("DATA_SOURCE:" + dataSource.getId())
                            .build();

                    assetTable.putItem(baseAsset.toBuilder()
                            .revisionKey(IdUtils.buildAssetRevisionKey("1"))
                            .build());
                    assetTable.putItem(baseAsset.toBuilder()
                            .revisionKey(Constants.ASSET_REVISION_LATEST)
                            .build());
                    added++;
                } else if (!dataSource.getProjectId().equals(existingLatest.getOwningProjectId())) {
                    skipped++;
                } else {
                    String now = Instant.now().toString();
                    String nextRev = String.valueOf(Integer.parseInt(existingLatest.getRevision()) + 1);
                    AssetListingDetails listing = existingLatest.getListing();
                    if (Boolean.TRUE.equals(dataSource.getPublishOnImport())) {
                        String listingId = (listing != null && listing.getListingId() != null)
                                ? listing.getListingId()
                                : IdUtils.generateListingId();
                        String listingRev = (listing != null && listing.getListingRevision() != null)
                                ? String.valueOf(Integer.parseInt(listing.getListingRevision()) + 1)
                                : "1";
                        listing = AssetListingDetails.builder()
                                .listingId(listingId)
                                .listingRevision(listingRev)
                                .listingStatus(ListingStatus.ACTIVE)
                                .build();
                    }

                    Asset updatedBase = existingLatest.toBuilder()
                            .revision(nextRev)
                            .name(input.getName())
                            .description(input.getDescription() != null ? input.getDescription() : existingLatest.getDescription())
                            .readOnlyFormsOutput(readOnlyForms != null ? readOnlyForms : existingLatest.getReadOnlyFormsOutput())
                            .listing(listing)
                            .listingId(listing != null ? listing.getListingId() : existingLatest.getListingId())
                            .createdAt(now)
                            .createdBy("DATA_SOURCE:" + dataSource.getId())
                            .build();

                    assetTable.putItem(updatedBase.toBuilder()
                            .revisionKey(IdUtils.buildAssetRevisionKey(nextRev))
                            .build());
                    assetTable.putItem(updatedBase.toBuilder()
                            .revisionKey(Constants.ASSET_REVISION_LATEST)
                            .build());
                    updated++;
                }
            }
        }

        return RunStatisticsForAssets.builder()
                .added(added)
                .updated(updated)
                .unchanged(0)
                .skipped(skipped)
                .failed(0)
                .build();
    }

    private static Asset findLatestAssetByExternalId(DynamoDbTable<Asset> assetTable, String externalIdKey) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(externalIdKey)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .limit(1)
                .build();
        var idx = assetTable.index(Constants.GSI_BY_EXTERNAL_ID);
        if (idx == null) {
            return null;
        }
        var pages = idx.query(queryReq);
        if (pages == null) {
            return null;
        }
        var iter = pages.iterator();
        if (iter.hasNext()) {
            List<Asset> items = iter.next().items();
            if (!items.isEmpty()) {
                return items.get(0);
            }
        }
        return null;
    }

    private static String resolveDefaultAssetType(String dataSourceType) {
        if ("GLUE".equalsIgnoreCase(dataSourceType)) {
            return "amazon.datazone.GlueTableAssetType";
        }
        if ("REDSHIFT".equalsIgnoreCase(dataSourceType)) {
            return "amazon.datazone.RedshiftTableAssetType";
        }
        return "amazon.datazone.CustomAssetType";
    }
}
