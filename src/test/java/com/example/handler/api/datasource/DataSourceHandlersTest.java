package com.example.handler.api.datasource;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Asset;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.FormOutput;
import com.example.model.Project;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnableSetting;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.pagination.sync.SdkIterable;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataSourceHandlersTest {

    @Mock
    private DynamoDbTable<DataSource> mockDsTable;
    @Mock
    private DynamoDbIndex<DataSource> mockDsDomainIndex;
    @Mock
    private DynamoDbIndex<DataSource> mockDsProjectIndex;
    @Mock
    private DynamoDbTable<DataSourceRun> mockRunTable;
    @Mock
    private DynamoDbIndex<DataSourceRun> mockRunByDsIndex;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetExternalIdIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvTable;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String ENV_ID = "env-12345678901234567890123456789012";
    private static final String DS_ID = "ds-123456789012345678901234567890123";
    private static final String RUN_ID = "run-12345678901234567890123456789012";

    @Test
    @SuppressWarnings("unchecked")
    void testCreateDataSourceWithEnvironmentReturns200() {
        CreateDataSource handler = new CreateDataSource(mockDsTable, mockDomainTable, mockProjectTable, mockEnvTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).projectId(PROJECT_ID).status(EnvironmentStatus.ACTIVE).build());
        when(mockDsTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockDsProjectIndex);

        SdkIterable<Page<DataSource>> emptyPages = mock(SdkIterable.class);
        when(mockDsProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DataSource>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"Sales Glue DS\",\"projectIdentifier\":\"%s\",\"environmentIdentifier\":\"%s\",\"type\":\"GLUE\","
                        + "\"publishOnImport\":true,\"configuration\":{\"glueRunConfiguration\":{\"dataAccessRole\":\"arn:aws:iam::123456789012:role/GlueRole\"}},"
                        + "\"assetFormsInput\":[{\"formName\":\"BizMeta\",\"typeIdentifier\":\"BusinessFormType\",\"content\":\"{\\\"owner\\\":\\\"sales\\\"}\"}]}",
                PROJECT_ID, ENV_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(200, resp.getStatusCode());
        ArgumentCaptor<DataSource> captor = ArgumentCaptor.forClass(DataSource.class);
        verify(mockDsTable).putItem(captor.capture());

        DataSource saved = captor.getValue();
        assertEquals(DOMAIN_ID, saved.getDomainId());
        assertEquals(PROJECT_ID, saved.getProjectId());
        assertEquals(ENV_ID, saved.getEnvironmentId());
        assertEquals(DataSourceStatus.READY, saved.getStatus());
        assertEquals(EnableSetting.ENABLED, saved.getEnableSetting());
        assertTrue(saved.getPublishOnImport());
        assertEquals(1, saved.getAssetFormsOutput().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateDataSourceV2WithConnectionIdentifierWithoutEnvironment() {
        CreateDataSource handler = new CreateDataSource(mockDsTable, mockDomainTable, mockProjectTable, mockEnvTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockDsTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockDsProjectIndex);

        SdkIterable<Page<DataSource>> emptyPages = mock(SdkIterable.class);
        when(mockDsProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DataSource>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"V2 Conn DS\",\"projectIdentifier\":\"%s\",\"connectionIdentifier\":\"conn-glue-01\",\"type\":\"GLUE\"}",
                PROJECT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(200, resp.getStatusCode());
        verify(mockEnvTable, never()).getItem(any(Key.class));
        ArgumentCaptor<DataSource> captor = ArgumentCaptor.forClass(DataSource.class);
        verify(mockDsTable).putItem(captor.capture());
        assertNull(captor.getValue().getEnvironmentId());
        assertEquals("conn-glue-01", captor.getValue().getConnectionId());
    }

    @Test
    void testCreateDataSourceEnvironmentInDifferentProjectReturns409() {
        CreateDataSource handler = new CreateDataSource(mockDsTable, mockDomainTable, mockProjectTable, mockEnvTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).projectId("other-proj").status(EnvironmentStatus.ACTIVE).build());

        String body = String.format(
                "{\"name\":\"DS\",\"projectIdentifier\":\"%s\",\"environmentIdentifier\":\"%s\",\"type\":\"GLUE\"}",
                PROJECT_ID, ENV_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(409, resp.getStatusCode());
        verify(mockDsTable, never()).putItem(any(DataSource.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testStartDataSourceRunImportsNewAssetAndUpdatesExistingRevisionWithPublishOnImport() throws Exception {
        StartDataSourceRun handler = new StartDataSourceRun(mockDsTable, mockRunTable, mockAssetTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());

        DataSource ds = DataSource.builder()
                .id(DS_ID)
                .domainId(DOMAIN_ID)
                .projectId(PROJECT_ID)
                .environmentId(ENV_ID)
                .type("GLUE")
                .status(DataSourceStatus.READY)
                .enableSetting(EnableSetting.ENABLED)
                .publishOnImport(true)
                .assetFormsOutput(List.of(FormOutput.builder().formName("BizMeta").typeName("BizType").typeRevision("1").build()))
                .build();
        when(mockDsTable.getItem(any(Key.class))).thenReturn(ds);
        when(mockAssetTable.index(Constants.GSI_BY_EXTERNAL_ID)).thenReturn(mockAssetExternalIdIndex);

        // First simulated asset doesn't exist yet -> added; second exists -> updated rev 1 -> 2
        SdkIterable<Page<Asset>> emptyPages = mock(SdkIterable.class);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator());

        Asset existingAsset = Asset.builder()
                .id("asset-existing")
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .owningProjectId(PROJECT_ID)
                .externalIdentifier("glue:sales.customers")
                .externalIdKey(DOMAIN_ID + "#glue:sales.customers")
                .name("customers")
                .typeIdentifier("amazon.datazone.GlueTableAssetType")
                .typeRevision("1")
                .firstRevisionCreatedAt("2026-01-01T00:00:00Z")
                .build();
        SdkIterable<Page<Asset>> existingPages = mock(SdkIterable.class);
        when(existingPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(existingAsset))).iterator());

        when(mockAssetExternalIdIndex.query(any(QueryEnhancedRequest.class)))
                .thenReturn(emptyPages)
                .thenReturn(existingPages);

        String body = "{\"simulatedAssets\":["
                + "{\"name\":\"orders\",\"externalIdentifier\":\"glue:sales.orders\",\"readOnlyForms\":[{\"formName\":\"GlueTableForm\",\"typeIdentifier\":\"amazon.datazone.GlueTableFormType\",\"content\":\"{}\"}]},"
                + "{\"name\":\"customers_v2\",\"externalIdentifier\":\"glue:sales.customers\"}"
                + "]}";

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", DS_ID))
                .withBody(body));

        assertEquals(200, resp.getStatusCode());
        DataSourceRun run = mapper.readValue(resp.getBody(), DataSourceRun.class);
        assertEquals(DataSourceRunStatus.SUCCESS, run.getStatus());
        assertEquals(1, run.getRunStatisticsForAssets().getAdded());
        assertEquals(1, run.getRunStatisticsForAssets().getUpdated());

        // 2 assets * 2 writes (REV#<n> + LATEST) = 4 putItem calls
        ArgumentCaptor<Asset> assetCaptor = ArgumentCaptor.forClass(Asset.class);
        verify(mockAssetTable, times(4)).putItem(assetCaptor.capture());

        Asset newAssetLatest = assetCaptor.getAllValues().get(1);
        assertEquals("LATEST", newAssetLatest.getRevisionKey());
        assertEquals("1", newAssetLatest.getRevision());
        assertEquals("amazon.datazone.GlueTableAssetType", newAssetLatest.getTypeIdentifier());
        assertEquals(ListingStatus.ACTIVE, newAssetLatest.getListing().getListingStatus());
        assertEquals(1, newAssetLatest.getReadOnlyFormsOutput().size());

        Asset updatedAssetLatest = assetCaptor.getAllValues().get(3);
        assertEquals("LATEST", updatedAssetLatest.getRevisionKey());
        assertEquals("2", updatedAssetLatest.getRevision());
        assertEquals(ListingStatus.ACTIVE, updatedAssetLatest.getListing().getListingStatus());

        // Verify DataSource lastRun metadata was updated
        ArgumentCaptor<DataSource> dsCaptor = ArgumentCaptor.forClass(DataSource.class);
        verify(mockDsTable).putItem(dsCaptor.capture());
        assertEquals(DataSourceRunStatus.SUCCESS, dsCaptor.getValue().getLastRunStatus());
        assertEquals(2, dsCaptor.getValue().getLastRunAssetCount());
    }

    @Test
    void testStartRunOnDisabledDataSourceReturns409() {
        StartDataSourceRun handler = new StartDataSourceRun(mockDsTable, mockRunTable, mockAssetTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockDsTable.getItem(any(Key.class)))
                .thenReturn(DataSource.builder()
                        .id(DS_ID)
                        .domainId(DOMAIN_ID)
                        .status(DataSourceStatus.READY)
                        .enableSetting(EnableSetting.DISABLED)
                        .build());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", DS_ID)));

        assertEquals(409, resp.getStatusCode());
        verify(mockRunTable, never()).putItem(any(DataSourceRun.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListDataSourcesReturnsDataSourceSummaryItems() {
        ListDataSources handler = new ListDataSources(mockDsTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(DOMAIN_ID).build());
        when(mockDsTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockDsDomainIndex);

        DataSource ds = DataSource.builder().id(DS_ID).domainId(DOMAIN_ID).projectId(PROJECT_ID).name("GlueDS").status(DataSourceStatus.READY).build();
        SdkIterable<Page<DataSource>> pages = mock(SdkIterable.class);
        when(mockDsDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(pages);
        when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(ds))).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("projectIdentifier", PROJECT_ID, "status", "READY")));

        assertEquals(200, resp.getStatusCode());
        assertTrue(resp.getBody().contains("\"dataSourceId\":\"" + DS_ID + "\""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteDataSourceCleansRunsAndReturns200WithPayload() {
        DeleteDataSource handler = new DeleteDataSource(mockDsTable, mockRunTable, mapper);

        DataSource ds = DataSource.builder().id(DS_ID).domainId(DOMAIN_ID).status(DataSourceStatus.READY).name("GlueDS").build();
        when(mockDsTable.getItem(any(Key.class))).thenReturn(ds);
        when(mockRunTable.index(Constants.GSI_BY_DATA_SOURCE)).thenReturn(mockRunByDsIndex);

        DataSourceRun run = DataSourceRun.builder().id(RUN_ID).dataSourceId(DS_ID).build();
        SdkIterable<Page<DataSourceRun>> runPages = mock(SdkIterable.class);
        when(mockRunByDsIndex.query(any(QueryEnhancedRequest.class))).thenReturn(runPages);
        when(runPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(run))).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", DS_ID)));

        assertEquals(200, resp.getStatusCode());
        assertTrue(resp.getBody().contains("\"status\":\"DELETING\""));
        verify(mockRunTable, times(1)).deleteItem(any(Key.class));
        verify(mockDsTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testGetAndListDataSourceRuns() {
        GetDataSourceRun getHandler = new GetDataSourceRun(mockRunTable, mapper);
        DataSourceRun run = DataSourceRun.builder().id(RUN_ID).domainId(DOMAIN_ID).dataSourceId(DS_ID).status(DataSourceRunStatus.SUCCESS).build();
        when(mockRunTable.getItem(any(Key.class))).thenReturn(run);

        assertEquals(200, getHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", RUN_ID))).getStatusCode());
        assertEquals(404, getHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "dzd-other", "identifier", RUN_ID))).getStatusCode());

        ListDataSourceRuns listHandler = new ListDataSourceRuns(mockRunTable, mockDsTable, mapper);
        when(mockDsTable.getItem(any(Key.class))).thenReturn(DataSource.builder().id(DS_ID).domainId(DOMAIN_ID).build());
        when(mockRunTable.index(Constants.GSI_BY_DATA_SOURCE)).thenReturn(mockRunByDsIndex);
        SdkIterable<Page<DataSourceRun>> pages = mock(SdkIterable.class);
        when(mockRunByDsIndex.query(any(QueryEnhancedRequest.class))).thenReturn(pages);
        when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(run))).iterator());

        assertEquals(200, listHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", DS_ID))
                .withQueryStringParameters(Map.of("status", "SUCCESS"))).getStatusCode());
    }
}
