package com.example.handler.api.asset;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateListingChangeSetResponse;
import com.example.dto.SearchResponse;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Asset;
import com.example.model.AssetListingDetails;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.utils.PaginationUtils;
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
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AssetHandlersTest {

    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetDomainIndex;
    @Mock
    private DynamoDbIndex<Asset> mockAssetProjectIndex;
    @Mock
    private DynamoDbIndex<Asset> mockAssetExternalIdIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<Subscription> mockSubscriptionTable;
    @Mock
    private DynamoDbIndex<Subscription> mockSubListingIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String ASSET_ID = "asset-123456789012345678901234567890";

    @Test
    @SuppressWarnings("unchecked")
    void testCreateAssetWritesRev1AndLatestAndHidesInternalKeys() throws Exception {
        CreateAsset handler = new CreateAsset(mockAssetTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockAssetTable.index(Constants.GSI_BY_EXTERNAL_ID)).thenReturn(mockAssetExternalIdIndex);

        SdkIterable<Page<Asset>> emptyPages = mock(SdkIterable.class);
        when(mockAssetExternalIdIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"orders_table\",\"owningProjectIdentifier\":\"%s\",\"typeIdentifier\":\"amazon.datazone.GlueTableAssetType\","
                        + "\"externalIdentifier\":\"glue:us-east-1:123456789012:sales.orders\","
                        + "\"formsInput\":[{\"formName\":\"GlueTableForm\",\"typeIdentifier\":\"amazon.datazone.GlueTableFormType\",\"content\":\"{\\\"columns\\\":[]}\"}]}",
                PROJECT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(201, resp.getStatusCode());
        assertFalse(resp.getBody().contains("revisionKey"));
        assertFalse(resp.getBody().contains("externalIdKey"));

        ArgumentCaptor<Asset> captor = ArgumentCaptor.forClass(Asset.class);
        verify(mockAssetTable, times(2)).putItem(captor.capture());

        List<Asset> savedRecords = captor.getAllValues();
        assertEquals("REV#1", savedRecords.get(0).getRevisionKey());
        assertEquals("LATEST", savedRecords.get(1).getRevisionKey());
        assertEquals("1", savedRecords.get(1).getRevision());
        assertEquals(1, savedRecords.get(1).getFormsOutput().size());
        assertEquals("GlueTableForm", savedRecords.get(1).getFormsOutput().get(0).getFormName());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateAssetDuplicateExternalIdentifierReturns409() {
        CreateAsset handler = new CreateAsset(mockAssetTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockAssetTable.index(Constants.GSI_BY_EXTERNAL_ID)).thenReturn(mockAssetExternalIdIndex);

        SdkIterable<Page<Asset>> existingPages = mock(SdkIterable.class);
        when(mockAssetExternalIdIndex.query(any(QueryEnhancedRequest.class))).thenReturn(existingPages);
        when(existingPages.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(Asset.builder().id("existing").build()))).iterator());

        String body = String.format(
                "{\"name\":\"orders\",\"owningProjectIdentifier\":\"%s\",\"typeIdentifier\":\"CustomType\",\"externalIdentifier\":\"ext-1\"}",
                PROJECT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(409, resp.getStatusCode());
        verify(mockAssetTable, never()).putItem(any(Asset.class));
    }

    @Test
    void testGetAssetLatestAndSpecificRevision() {
        GetAsset handler = new GetAsset(mockAssetTable, mapper);

        Asset rev2 = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("2")
                .domainId(DOMAIN_ID)
                .name("Orders v2")
                .listing(AssetListingDetails.builder()
                        .listingId("lst-1")
                        .listingRevision("3")
                        .listingStatus(ListingStatus.ACTIVE)
                        .build())
                .build();
        Asset rev1 = Asset.builder().id(ASSET_ID).revisionKey("REV#1").revision("1").domainId(DOMAIN_ID).name("Orders v1").build();

        when(mockAssetTable.getItem(Key.builder().partitionValue(ASSET_ID).sortValue("LATEST").build())).thenReturn(rev2);
        when(mockAssetTable.getItem(Key.builder().partitionValue(ASSET_ID).sortValue("REV#1").build())).thenReturn(rev1);

        APIGatewayProxyResponseEvent latestResp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID)));
        assertEquals(200, latestResp.getStatusCode());
        assertTrue(latestResp.getBody().contains("Orders v2"));
        assertTrue(latestResp.getBody().contains("\"listingId\":\"lst-1\""));
        assertFalse(latestResp.getBody().contains("listingRevision"));

        APIGatewayProxyResponseEvent rev1Resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID))
                .withQueryStringParameters(Map.of("revision", "1")));
        assertEquals(200, rev1Resp.getStatusCode());
        assertTrue(rev1Resp.getBody().contains("Orders v1"));

        APIGatewayProxyResponseEvent badRevResp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID))
                .withQueryStringParameters(Map.of("revision", "abc")));
        assertEquals(400, badRevResp.getStatusCode());
    }

    @Test
    void testCreateAssetRevisionIncrementsRevisionAndPreservesFirstRevisionMeta() {
        CreateAssetRevision handler = new CreateAssetRevision(mockAssetTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockAssetTable.getItem(any(Key.class))).thenReturn(Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .owningProjectId(PROJECT_ID)
                .typeIdentifier("amazon.datazone.GlueTableAssetType")
                .typeRevision("1")
                .firstRevisionCreatedAt("2026-01-01T00:00:00Z")
                .firstRevisionCreatedBy("SYSTEM")
                .name("Orders v1")
                .build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID))
                .withBody("{\"name\":\"Orders v2\",\"description\":\"Added amount column\"}"));

        assertEquals(201, resp.getStatusCode());
        ArgumentCaptor<Asset> captor = ArgumentCaptor.forClass(Asset.class);
        verify(mockAssetTable, times(2)).putItem(captor.capture());

        assertEquals("REV#2", captor.getAllValues().get(0).getRevisionKey());
        assertEquals("LATEST", captor.getAllValues().get(1).getRevisionKey());
        assertEquals("2", captor.getAllValues().get(1).getRevision());
        assertEquals("2026-01-01T00:00:00Z", captor.getAllValues().get(1).getFirstRevisionCreatedAt());
    }

    @Test
    void testListingChangeSetPublishAndUnpublish() throws Exception {
        CreateListingChangeSet handler = new CreateListingChangeSet(mockAssetTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());

        Asset latest = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .owningProjectId(PROJECT_ID)
                .name("Orders")
                .build();
        when(mockAssetTable.getItem(Key.builder().partitionValue(ASSET_ID).sortValue("LATEST").build())).thenReturn(latest);

        // Publish
        APIGatewayProxyResponseEvent pubResp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"action\":\"PUBLISH\",\"entityType\":\"ASSET\",\"entityIdentifier\":\"%s\"}", ASSET_ID)));

        assertEquals(200, pubResp.getStatusCode());
        CreateListingChangeSetResponse pubBody = mapper.readValue(pubResp.getBody(), CreateListingChangeSetResponse.class);
        assertNotNull(pubBody.getListingId());
        assertEquals("1", pubBody.getListingRevision());
        assertEquals(ListingStatus.ACTIVE, pubBody.getStatus());

        // Unpublish
        APIGatewayProxyResponseEvent unpubResp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"action\":\"UNPUBLISH\",\"entityType\":\"ASSET\",\"entityIdentifier\":\"%s\"}", ASSET_ID)));

        assertEquals(200, unpubResp.getStatusCode());
        CreateListingChangeSetResponse unpubBody = mapper.readValue(unpubResp.getBody(), CreateListingChangeSetResponse.class);
        assertEquals(ListingStatus.INACTIVE, unpubBody.getStatus());

        // Second unpublish fails with 409
        APIGatewayProxyResponseEvent unpubAgain = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"action\":\"UNPUBLISH\",\"entityType\":\"ASSET\",\"entityIdentifier\":\"%s\"}", ASSET_ID)));
        assertEquals(409, unpubAgain.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteAssetBlockedWhenPublishedOrApprovedSubAndDeletesAllRevisionsWhenClear() {
        DeleteAsset handler = new DeleteAsset(mockAssetTable, mockSubscriptionTable, mapper);

        // Published asset cannot be deleted -> 409
        Asset published = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .domainId(DOMAIN_ID)
                .listingId("lst-1")
                .listing(AssetListingDetails.builder().listingId("lst-1").listingStatus(ListingStatus.ACTIVE).build())
                .build();
        when(mockAssetTable.getItem(any(Key.class))).thenReturn(published);

        APIGatewayProxyResponseEvent blocked = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID)));
        assertEquals(409, blocked.getStatusCode());
        verify(mockAssetTable, never()).deleteItem(any(Key.class));

        // Unpublished asset with an APPROVED subscription still cannot be deleted -> 409
        Asset unpublished = published.toBuilder()
                .listing(AssetListingDetails.builder().listingId("lst-1").listingStatus(ListingStatus.INACTIVE).build())
                .build();
        when(mockAssetTable.getItem(any(Key.class))).thenReturn(unpublished);
        when(mockSubscriptionTable.index(Constants.GSI_BY_LISTING)).thenReturn(mockSubListingIndex);
        SdkIterable<Page<Subscription>> approvedSubs = mock(SdkIterable.class);
        when(mockSubListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(approvedSubs);
        when(approvedSubs.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(Subscription.builder().id("sub-1").status(SubscriptionStatus.APPROVED).build()))).iterator());

        APIGatewayProxyResponseEvent blockedBySub = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID)));
        assertEquals(409, blockedBySub.getStatusCode());
        verify(mockAssetTable, never()).deleteItem(any(Key.class));

        // Unpublished asset with only REVOKED subscription deletes LATEST + REV#1 + REV#2 -> 204
        SdkIterable<Page<Subscription>> revokedSubs = mock(SdkIterable.class);
        when(mockSubListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(revokedSubs);
        when(revokedSubs.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(Subscription.builder().id("sub-1").status(SubscriptionStatus.REVOKED).build()))).iterator());

        PageIterable<Asset> allRevs = mock(PageIterable.class);
        when(mockAssetTable.query(any(QueryEnhancedRequest.class))).thenReturn(allRevs);
        when(allRevs.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                unpublished,
                Asset.builder().id(ASSET_ID).revisionKey("REV#1").build(),
                Asset.builder().id(ASSET_ID).revisionKey("REV#2").build()
        ))).iterator());

        APIGatewayProxyResponseEvent deleted = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_ID)));
        assertEquals(204, deleted.getStatusCode());
        verify(mockAssetTable, times(3)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSearchAssetsByProjectAndSearchText() throws Exception {
        SearchAssets handler = new SearchAssets(mockAssetTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(DOMAIN_ID).build());
        when(mockAssetTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockAssetProjectIndex);

        Asset matched = Asset.builder().id(ASSET_ID).revisionKey("LATEST").revision("1")
                .domainId(DOMAIN_ID).owningProjectId(PROJECT_ID).name("sales_orders").build();
        SdkIterable<Page<Asset>> pages = mock(SdkIterable.class);
        when(mockAssetProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(pages);
        when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(matched))).iterator());

        String token = PaginationUtils.encodeToken(Map.of(
                "owningProjectId", AttributeValue.builder().s(PROJECT_ID).build(),
                "id", AttributeValue.builder().s(ASSET_ID).build(),
                "revisionKey", AttributeValue.builder().s("LATEST").build()
        ));

        String body = String.format(
                "{\"searchScope\":\"ASSET\",\"owningProjectIdentifier\":\"%s\",\"searchText\":\"orders\",\"maxResults\":10,\"nextToken\":\"%s\"}",
                PROJECT_ID, token);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(200, resp.getStatusCode());
        assertTrue(resp.getBody().contains("\"identifier\":\"" + ASSET_ID + "\""));
        assertFalse(resp.getBody().contains("\"formsOutput\""));
        SearchResponse searchResp = mapper.readValue(resp.getBody(), SearchResponse.class);
        assertEquals(1, searchResp.getTotalMatchCount());
        assertEquals(ASSET_ID, searchResp.getItems().get(0).getAssetItem().getIdentifier());
        assertEquals("sales_orders", searchResp.getItems().get(0).getAssetItem().getName());
    }
}
