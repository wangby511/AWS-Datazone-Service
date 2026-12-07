package com.example.handler.api.enterprise;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.handler.api.asset.CreateListingChangeSet;
import com.example.handler.api.asset.DeleteAsset;
import com.example.handler.api.asset.GetListing;
import com.example.handler.api.asset.SearchAssets;
import com.example.handler.api.asset.SearchListings;
import com.example.handler.api.dataproduct.*;
import com.example.handler.api.subscription.AcceptSubscriptionRequest;
import com.example.handler.api.subscription.CreateSubscriptionRequest;
import com.example.model.*;
import com.example.model.StatusEnums.*;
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

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EnterpriseConsumptionHandlersTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<ProjectMembership> mockMembershipTable;
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbTable<FormType> mockFormTypeTable;
    @Mock
    private DynamoDbTable<Glossary> mockGlossaryTable;
    @Mock
    private DynamoDbTable<GlossaryTerm> mockGlossaryTermTable;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetDomainIndex;
    @Mock
    private DynamoDbIndex<Asset> mockAssetListingIndex;
    @Mock
    private DynamoDbTable<DataProduct> mockDataProductTable;
    @Mock
    private DynamoDbIndex<DataProduct> mockDataProductDomainIndex;
    @Mock
    private DynamoDbIndex<DataProduct> mockDataProductListingIndex;
    @Mock
    private DynamoDbTable<SubscriptionRequest> mockSubReqTable;
    @Mock
    private DynamoDbIndex<SubscriptionRequest> mockSubReqRequesterIndex;
    @Mock
    private DynamoDbTable<Subscription> mockSubTable;
    @Mock
    private DynamoDbIndex<Subscription> mockSubListingIndex;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockTargetTable;
    @Mock
    private DynamoDbIndex<SubscriptionTarget> mockTargetProjectIndex;
    @Mock
    private DynamoDbTable<SubscriptionGrant> mockGrantTable;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PRODUCER_PROJ_ID = "proj-prod-1234567890123456789012345";
    private static final String CONSUMER_PROJ_ID = "proj-cons-1234567890123456789012345";
    private static final String ASSET_1_ID = "asset-orders-123456789012345678901";
    private static final String ASSET_2_ID = "asset-customers-123456789012345678";

    @Test
    @SuppressWarnings("unchecked")
    void testDataProductLifecyclePublishingMultiAssetSubscriptionAndDeletionGuards() throws Exception {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PRODUCER_PROJ_ID).build()))
                .thenReturn(Project.builder().id(PRODUCER_PROJ_ID).domainId(DOMAIN_ID).name("Producer").projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(CONSUMER_PROJ_ID).build()))
                .thenReturn(Project.builder().id(CONSUMER_PROJ_ID).domainId(DOMAIN_ID).name("Consumer").projectStatus(ProjectStatus.ACTIVE).build());

        Asset ordersAsset = Asset.builder()
                .id(ASSET_1_ID).revisionKey(Constants.ASSET_REVISION_LATEST).revision("1")
                .domainId(DOMAIN_ID).owningProjectId(PRODUCER_PROJ_ID)
                .name("Orders").typeIdentifier("amazon.datazone.GlueTableAssetType").build();
        Asset customersAsset = Asset.builder()
                .id(ASSET_2_ID).revisionKey(Constants.ASSET_REVISION_LATEST).revision("2")
                .domainId(DOMAIN_ID).owningProjectId(PRODUCER_PROJ_ID)
                .name("Customers").typeIdentifier("amazon.datazone.GlueTableAssetType").build();
        Asset foreignAsset = Asset.builder()
                .id("asset-foreign").revisionKey(Constants.ASSET_REVISION_LATEST).revision("1")
                .domainId(DOMAIN_ID).owningProjectId(CONSUMER_PROJ_ID).name("Foreign").build();

        when(mockAssetTable.getItem(Key.builder().partitionValue(ASSET_1_ID).sortValue(Constants.ASSET_REVISION_LATEST).build())).thenReturn(ordersAsset);
        when(mockAssetTable.getItem(Key.builder().partitionValue(ASSET_2_ID).sortValue(Constants.ASSET_REVISION_LATEST).build())).thenReturn(customersAsset);
        when(mockAssetTable.getItem(Key.builder().partitionValue("asset-foreign").sortValue(Constants.ASSET_REVISION_LATEST).build())).thenReturn(foreignAsset);

        when(mockDataProductTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockDataProductDomainIndex);
        SdkIterable<Page<DataProduct>> emptyDpPages = mock(SdkIterable.class);
        when(mockDataProductDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyDpPages);
        when(emptyDpPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(Collections.<DataProduct>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<DataProduct>emptyList())).iterator());

        CreateDataProduct createDp = new CreateDataProduct(
                mockDataProductTable, mockAssetTable, mockDomainTable, mockProjectTable,
                mockFormTypeTable, mockGlossaryTermTable, mockGlossaryTable,
                mockMembershipTable, mockUserProfileTable, mapper);

        // 1. Cross-project asset packaging blocked -> 409
        String foreignBody = mapper.writeValueAsString(Map.of(
                "name", "CommercePack",
                "owningProjectIdentifier", PRODUCER_PROJ_ID,
                "items", List.of(Map.of("itemType", "ASSET", "identifier", "asset-foreign"))));
        assertEquals(409, createDp.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(foreignBody)).getStatusCode());

        // 2. Valid DataProduct creation with 2 packaged assets -> 201
        String validDpBody = mapper.writeValueAsString(Map.of(
                "name", "CommercePack",
                "description", "Orders + Customers bundle",
                "owningProjectIdentifier", PRODUCER_PROJ_ID,
                "items", List.of(
                        Map.of("itemType", "ASSET", "identifier", ASSET_1_ID),
                        Map.of("itemType", "ASSET", "identifier", ASSET_2_ID))));
        APIGatewayProxyResponseEvent dpResp = createDp.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(validDpBody));
        assertEquals(201, dpResp.getStatusCode());

        ArgumentCaptor<DataProduct> dpCap = ArgumentCaptor.forClass(DataProduct.class);
        verify(mockDataProductTable, times(2)).putItem(dpCap.capture());
        DataProduct dpLatest = dpCap.getAllValues().get(1);
        assertEquals("1", dpLatest.getRevision());
        assertEquals(2, dpLatest.getItems().size());
        assertEquals("2", dpLatest.getItems().get(1).getRevision());

        // 3. CreateDataProductRevision increments revision to "2" & ListDataProductRevisions returns both
        when(mockDataProductTable.getItem(Key.builder().partitionValue(dpLatest.getId()).sortValue(Constants.ASSET_REVISION_LATEST).build()))
                .thenReturn(dpLatest);
        CreateDataProductRevision createRev = new CreateDataProductRevision(
                mockDataProductTable, mockAssetTable, mockDomainTable, mockProjectTable,
                mockFormTypeTable, mockGlossaryTermTable, mockGlossaryTable,
                mockMembershipTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent rev2Resp = createRev.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", dpLatest.getId()))
                .withBody("{\"name\":\"CommercePack\",\"description\":\"Updated bundle v2\"}"));
        assertEquals(201, rev2Resp.getStatusCode());
        assertTrue(rev2Resp.getBody().contains("\"revision\":\"2\""));

        ArgumentCaptor<DataProduct> revCap = ArgumentCaptor.forClass(DataProduct.class);
        verify(mockDataProductTable, times(4)).putItem(revCap.capture());
        DataProduct rev2Latest = revCap.getAllValues().get(3);
        assertEquals("2", rev2Latest.getRevision());

        PageIterable<DataProduct> revPages = mock(PageIterable.class);
        when(mockDataProductTable.query(any(QueryEnhancedRequest.class))).thenReturn(revPages);
        when(revPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(dpLatest, rev2Latest))).iterator());
        ListDataProductRevisions listRevs = new ListDataProductRevisions(mockDataProductTable, mapper);
        APIGatewayProxyResponseEvent listRevsResp = listRevs.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", dpLatest.getId())));
        assertEquals(200, listRevsResp.getStatusCode());
        assertTrue(listRevsResp.getBody().contains("\"revision\":\"2\""));

        // 4. Publish DataProduct via CreateListingChangeSet(entityType=DATA_PRODUCT)
        when(mockDataProductTable.getItem(Key.builder().partitionValue(dpLatest.getId()).sortValue(Constants.ASSET_REVISION_LATEST).build()))
                .thenReturn(rev2Latest);
        CreateListingChangeSet publish = new CreateListingChangeSet(
                mockAssetTable, mockDomainTable, mockMembershipTable, mockUserProfileTable, mockDataProductTable, mapper);
        APIGatewayProxyResponseEvent pubResp = publish.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"action\":\"PUBLISH\",\"entityType\":\"DATA_PRODUCT\",\"entityIdentifier\":\"%s\"}",
                        dpLatest.getId())));
        assertEquals(200, pubResp.getStatusCode());
        assertNotNull(rev2Latest.getListingId());
        assertEquals(ListingStatus.ACTIVE, rev2Latest.getListing().getListingStatus());

        // 5. GetListing & SearchListings & Search(DATA_PRODUCT) surface the published DataProduct
        when(mockAssetTable.index(Constants.GSI_BY_LISTING_ID)).thenReturn(mockAssetListingIndex);
        SdkIterable<Page<Asset>> noListedAsset = mock(SdkIterable.class);
        when(mockAssetListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noListedAsset);
        when(noListedAsset.iterator()).thenReturn(
                Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator());

        when(mockDataProductTable.index(Constants.GSI_BY_LISTING_ID)).thenReturn(mockDataProductListingIndex);
        SdkIterable<Page<DataProduct>> listedDpPage = mock(SdkIterable.class);
        when(mockDataProductListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(listedDpPage);
        when(listedDpPage.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(rev2Latest))).iterator(),
                Collections.singletonList(Page.create(List.of(rev2Latest))).iterator(),
                Collections.singletonList(Page.create(List.of(rev2Latest))).iterator());

        GetListing getListing = new GetListing(mockAssetTable, mockDataProductTable, mapper);
        APIGatewayProxyResponseEvent getLstResp = getListing.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", rev2Latest.getListingId())));
        assertEquals(200, getLstResp.getStatusCode());
        assertTrue(getLstResp.getBody().contains("dataProductListing"));

        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetDomainIndex);
        SdkIterable<Page<Asset>> emptyAssetDomain = mock(SdkIterable.class);
        when(mockAssetDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyAssetDomain);
        when(emptyAssetDomain.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator());

        SdkIterable<Page<DataProduct>> oneDpDomain = mock(SdkIterable.class);
        when(mockDataProductDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(oneDpDomain);
        when(oneDpDomain.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(rev2Latest))).iterator(),
                Collections.singletonList(Page.create(List.of(rev2Latest))).iterator(),
                Collections.singletonList(Page.create(List.of(rev2Latest))).iterator());

        SearchListings searchListings = new SearchListings(mockAssetTable, mockDomainTable, mockDataProductTable, mapper);
        APIGatewayProxyResponseEvent slResp = searchListings.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchText\":\"Commerce\"}"));
        assertEquals(200, slResp.getStatusCode());
        assertTrue(slResp.getBody().contains("dataProductListing"));

        SearchAssets search = new SearchAssets(mockAssetTable, mockDomainTable, mockGlossaryTable, mockGlossaryTermTable, mockDataProductTable, mapper);
        APIGatewayProxyResponseEvent dpSearchResp = search.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchScope\":\"DATA_PRODUCT\",\"searchText\":\"Commerce\"}"));
        assertEquals(200, dpSearchResp.getStatusCode());
        assertTrue(dpSearchResp.getBody().contains("dataProductItem"));

        // 6. Subscribe to DataProduct & Accept with AssetFilter assetScopes -> creates multi-asset SubscriptionGrant!
        when(mockSubReqTable.index(Constants.GSI_BY_REQUESTER_PROJECT)).thenReturn(mockSubReqRequesterIndex);
        SdkIterable<Page<SubscriptionRequest>> emptyReqs = mock(SdkIterable.class);
        when(mockSubReqRequesterIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyReqs);
        when(emptyReqs.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<SubscriptionRequest>emptyList())).iterator());

        when(mockSubTable.index(Constants.GSI_BY_LISTING)).thenReturn(mockSubListingIndex);
        SdkIterable<Page<Subscription>> emptySubs = mock(SdkIterable.class);
        when(mockSubListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptySubs);
        when(emptySubs.iterator()).thenReturn(
                Collections.singletonList(Page.create(Collections.<Subscription>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<Subscription>emptyList())).iterator());

        CreateSubscriptionRequest createSubReq = new CreateSubscriptionRequest(
                mockSubReqTable, mockSubTable, mockAssetTable, mockDomainTable, mockProjectTable,
                mockMembershipTable, mockUserProfileTable, mockDataProductTable, mapper);
        String subReqBody = mapper.writeValueAsString(Map.of(
                "requestReason", "Need Commerce bundle",
                "subscribedListings", List.of(Map.of("identifier", rev2Latest.getListingId())),
                "subscribedPrincipals", List.of(Map.of("project", Map.of("identifier", CONSUMER_PROJ_ID)))));
        APIGatewayProxyResponseEvent subReqResp = createSubReq.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(subReqBody));
        assertEquals(201, subReqResp.getStatusCode());
        ArgumentCaptor<SubscriptionRequest> srCap = ArgumentCaptor.forClass(SubscriptionRequest.class);
        verify(mockSubReqTable).putItem(srCap.capture());
        SubscriptionRequest createdSubReq = srCap.getValue();
        assertNotNull(createdSubReq.getSubscribedListings().get(0).getItem().getProductListing());

        // Accept subscription request -> auto-creates multi-asset SubscriptionGrant
        when(mockSubReqTable.getItem(Key.builder().partitionValue(createdSubReq.getId()).build())).thenReturn(createdSubReq);
        when(mockTargetTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockTargetProjectIndex);
        SdkIterable<Page<SubscriptionTarget>> targetPages = mock(SdkIterable.class);
        when(mockTargetProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(targetPages);
        when(targetPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                SubscriptionTarget.builder()
                        .id("st-auto").domainId(DOMAIN_ID).projectId(CONSUMER_PROJ_ID).environmentId("env-cons")
                        .applicableAssetTypes(List.of("amazon.datazone.GlueTableAssetType"))
                        .subscriptionGrantCreationMode(SubscriptionGrantCreationMode.AUTOMATIC)
                        .build()))).iterator());

        AcceptSubscriptionRequest accept = new AcceptSubscriptionRequest(
                mockSubReqTable, mockSubTable, mockTargetTable, mockGrantTable, mockAssetTable,
                mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable,
                mockDataProductTable, mapper);
        String acceptBody = mapper.writeValueAsString(Map.of(
                "decisionComment", "Approved data product bundle"));
        APIGatewayProxyResponseEvent acceptResp = accept.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", createdSubReq.getId()))
                .withBody(acceptBody));
        assertEquals(200, acceptResp.getStatusCode());

        ArgumentCaptor<SubscriptionGrant> grantCap = ArgumentCaptor.forClass(SubscriptionGrant.class);
        verify(mockGrantTable).putItem(grantCap.capture());
        SubscriptionGrant autoGrant = grantCap.getValue();
        assertEquals(2, autoGrant.getAssets().size());

        // 7. Guards: DeleteAsset blocked while packaged in DataProduct (409); DeleteDataProduct blocked while ACTIVE listing (409)
        DeleteAsset deleteAsset = new DeleteAsset(
                mockAssetTable, mockSubTable, mockMembershipTable, mockUserProfileTable,
                mockDataProductTable, mapper);
        assertEquals(409, deleteAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ASSET_1_ID))).getStatusCode());

        DeleteDataProduct deleteDp = new DeleteDataProduct(
                mockDataProductTable, mockSubTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(409, deleteDp.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", dpLatest.getId()))).getStatusCode());
    }
}
