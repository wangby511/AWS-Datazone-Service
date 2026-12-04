package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.ListingResponse;
import com.example.dto.SearchListingsResponse;
import com.example.handler.EnvironmentDispatcher;
import com.example.handler.api.asset.GetListing;
import com.example.handler.api.asset.SearchListings;
import com.example.model.Asset;
import com.example.model.AssetListingDetails;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.SubscribedListing;
import com.example.model.SubscribedPrincipal;
import com.example.model.SubscribedPrincipal.SubscribedProject;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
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
class SubscriptionAndListingHandlersTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvTable;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetDomainIndex;
    @Mock
    private DynamoDbIndex<Asset> mockAssetListingIndex;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockTargetTable;
    @Mock
    private DynamoDbIndex<SubscriptionTarget> mockTargetEnvIndex;
    @Mock
    private DynamoDbIndex<SubscriptionTarget> mockTargetProjIndex;
    @Mock
    private DynamoDbTable<SubscriptionRequest> mockReqTable;
    @Mock
    private DynamoDbIndex<SubscriptionRequest> mockReqDomainIndex;
    @Mock
    private DynamoDbIndex<SubscriptionRequest> mockReqRequesterIndex;
    @Mock
    private DynamoDbTable<Subscription> mockSubTable;
    @Mock
    private DynamoDbIndex<Subscription> mockSubDomainIndex;
    @Mock
    private DynamoDbIndex<Subscription> mockSubListingIndex;
    @Mock
    private DynamoDbTable<SubscriptionGrant> mockGrantTable;
    @Mock
    private DynamoDbIndex<SubscriptionGrant> mockGrantDomainIndex;
    @Mock
    private DynamoDbIndex<SubscriptionGrant> mockGrantSubIndex;
    @Mock
    private DynamoDbIndex<SubscriptionGrant> mockGrantTargetIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PRODUCER_PROJ_ID = "proj-producer-12345678901234567890";
    private static final String CONSUMER_PROJ_ID = "proj-consumer-12345678901234567890";
    private static final String ENV_ID = "env-consumer-123456789012345678901";
    private static final String ASSET_ID = "asset-orders-123456789012345678901";
    private static final String LISTING_ID = "lst-orders-12345678901234567890123";
    private static final String TARGET_ID = "st-glue-12345678901234567890123456";
    private static final String SUB_REQ_ID = "sr-1234567890123456789012345678901";
    private static final String SUB_ID = "sub-123456789012345678901234567890";
    private static final String GRANT_ID = "sg-1234567890123456789012345678901";
    private static final String ROLE_ARN = "arn:aws:iam::123456789012:role/DataZoneManageAccessRole";

    @Test
    @SuppressWarnings("unchecked")
    void testGetListingAndSearchListingsOnlyReturnsActive() throws Exception {
        Asset activeAsset = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .owningProjectId(PRODUCER_PROJ_ID)
                .name("sales_orders")
                .typeIdentifier("amazon.datazone.GlueTableAssetType")
                .listingId(LISTING_ID)
                .listing(AssetListingDetails.builder()
                        .listingId(LISTING_ID)
                        .listingRevision("1")
                        .listingStatus(ListingStatus.ACTIVE)
                        .build())
                .build();

        Asset draftAsset = Asset.builder()
                .id("asset-draft")
                .revisionKey("LATEST")
                .domainId(DOMAIN_ID)
                .name("draft_table")
                .build();

        // GetListing
        GetListing getListing = new GetListing(mockAssetTable, mapper);
        when(mockAssetTable.index(Constants.GSI_BY_LISTING_ID)).thenReturn(mockAssetListingIndex);
        SdkIterable<Page<Asset>> listingPages = mock(SdkIterable.class);
        when(mockAssetListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(listingPages);
        when(listingPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(activeAsset))).iterator());

        APIGatewayProxyResponseEvent getResp = getListing.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", LISTING_ID)));
        assertEquals(200, getResp.getStatusCode());
        ListingResponse lr = mapper.readValue(getResp.getBody(), ListingResponse.class);
        assertEquals(LISTING_ID, lr.getId());
        assertEquals(ASSET_ID, lr.getItem().getAssetListing().getAssetId());

        // SearchListings filters out unpublished draft assets
        SearchListings searchListings = new SearchListings(mockAssetTable, mockDomainTable, mapper);
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(DOMAIN_ID).build());
        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetDomainIndex);
        SdkIterable<Page<Asset>> domainPages = mock(SdkIterable.class);
        when(mockAssetDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(domainPages);
        when(domainPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(activeAsset, draftAsset))).iterator());

        APIGatewayProxyResponseEvent searchResp = searchListings.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchText\":\"orders\"}"));
        assertEquals(200, searchResp.getStatusCode());
        SearchListingsResponse slr = mapper.readValue(searchResp.getBody(), SearchListingsResponse.class);
        assertEquals(1, slr.getTotalMatchCount());
        assertEquals(LISTING_ID, slr.getItems().get(0).getAssetListing().getListingId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateSubscriptionTargetSuccess() {
        CreateSubscriptionTarget handler = new CreateSubscriptionTarget(mockTargetTable, mockDomainTable, mockEnvTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).projectId(CONSUMER_PROJ_ID).status(EnvironmentStatus.ACTIVE).build());
        when(mockTargetTable.index(Constants.GSI_BY_ENVIRONMENT)).thenReturn(mockTargetEnvIndex);
        SdkIterable<Page<SubscriptionTarget>> empty = mock(SdkIterable.class);
        when(mockTargetEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(empty);
        when(empty.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<SubscriptionTarget>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"Glue Consumer Target\",\"type\":\"GlueSubscriptionTargetType\","
                        + "\"manageAccessRole\":\"%s\",\"applicableAssetTypes\":[\"GlueTableAssetType\"],"
                        + "\"authorizedPrincipals\":[\"%s\"],\"subscriptionTargetConfig\":[{\"formName\":\"GlueSubscriptionTargetConfig\",\"content\":\"{}\"}]}",
                ROLE_ARN, ROLE_ARN);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID))
                .withBody(body));

        assertEquals(201, resp.getStatusCode());
        ArgumentCaptor<SubscriptionTarget> captor = ArgumentCaptor.forClass(SubscriptionTarget.class);
        verify(mockTargetTable).putItem(captor.capture());
        assertEquals(CONSUMER_PROJ_ID, captor.getValue().getProjectId());
        assertEquals(SubscriptionGrantCreationMode.AUTOMATIC, captor.getValue().getSubscriptionGrantCreationMode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateAndAcceptSubscriptionRequestCreatesSubscriptionAndAutoGrants() throws Exception {
        // 1. CreateSubscriptionRequest
        CreateSubscriptionRequest createHandler = new CreateSubscriptionRequest(
                mockReqTable, mockSubTable, mockAssetTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(CONSUMER_PROJ_ID).build()))
                .thenReturn(Project.builder().id(CONSUMER_PROJ_ID).domainId(DOMAIN_ID).name("BI Team").projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PRODUCER_PROJ_ID).build()))
                .thenReturn(Project.builder().id(PRODUCER_PROJ_ID).domainId(DOMAIN_ID).name("Sales Team").projectStatus(ProjectStatus.ACTIVE).build());

        Asset listedAsset = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .owningProjectId(PRODUCER_PROJ_ID)
                .name("sales_orders")
                .typeIdentifier("amazon.datazone.GlueTableAssetType")
                .listingId(LISTING_ID)
                .listing(AssetListingDetails.builder()
                        .listingId(LISTING_ID)
                        .listingRevision("1")
                        .listingStatus(ListingStatus.ACTIVE)
                        .build())
                .build();

        when(mockAssetTable.index(Constants.GSI_BY_LISTING_ID)).thenReturn(mockAssetListingIndex);
        SdkIterable<Page<Asset>> assetPages = mock(SdkIterable.class);
        when(mockAssetListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(assetPages);
        when(assetPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(listedAsset))).iterator(),
                Collections.singletonList(Page.create(List.of(listedAsset))).iterator());

        when(mockReqTable.index(Constants.GSI_BY_REQUESTER_PROJECT)).thenReturn(mockReqRequesterIndex);
        SdkIterable<Page<SubscriptionRequest>> noPendingReqs = mock(SdkIterable.class);
        when(mockReqRequesterIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noPendingReqs);
        when(noPendingReqs.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<SubscriptionRequest>emptyList())).iterator());

        when(mockSubTable.index(Constants.GSI_BY_LISTING)).thenReturn(mockSubListingIndex);
        SdkIterable<Page<Subscription>> noSubs = mock(SdkIterable.class);
        when(mockSubListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noSubs);
        when(noSubs.iterator()).thenReturn(
                Collections.singletonList(Page.create(Collections.<Subscription>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<Subscription>emptyList())).iterator());

        String createBody = String.format(
                "{\"requestReason\":\"Need sales orders for Q4 dashboard\",\"subscribedListings\":[{\"identifier\":\"%s\"}],"
                        + "\"subscribedPrincipals\":[{\"project\":{\"identifier\":\"%s\"}}]}",
                LISTING_ID, CONSUMER_PROJ_ID);

        APIGatewayProxyResponseEvent createResp = createHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(createBody));

        assertEquals(201, createResp.getStatusCode());
        ArgumentCaptor<SubscriptionRequest> reqCaptor = ArgumentCaptor.forClass(SubscriptionRequest.class);
        verify(mockReqTable).putItem(reqCaptor.capture());
        SubscriptionRequest createdReq = reqCaptor.getValue();
        assertEquals(SubscriptionRequestStatus.PENDING, createdReq.getStatus());
        assertEquals(PRODUCER_PROJ_ID, createdReq.getApproverProjectId());
        assertEquals(CONSUMER_PROJ_ID, createdReq.getRequesterProjectId());

        // 2. AcceptSubscriptionRequest -> transitions to ACCEPTED, provisions Subscription(APPROVED),
        //    and auto-creates SubscriptionGrant ONLY for matching AUTOMATIC target (skips MANUAL & mismatched type)
        AcceptSubscriptionRequest acceptHandler = new AcceptSubscriptionRequest(
                mockReqTable, mockSubTable, mockTargetTable, mockGrantTable,
                mockAssetTable, mockDomainTable, mockProjectTable, mapper);
        when(mockReqTable.getItem(any(Key.class))).thenReturn(createdReq);

        SubscriptionTarget autoMatchingTarget = SubscriptionTarget.builder()
                .id(TARGET_ID)
                .domainId(DOMAIN_ID)
                .environmentId(ENV_ID)
                .projectId(CONSUMER_PROJ_ID)
                .subscriptionGrantCreationMode(SubscriptionGrantCreationMode.AUTOMATIC)
                .applicableAssetTypes(List.of("amazon.datazone.GlueTableAssetType"))
                .build();
        SubscriptionTarget manualTarget = SubscriptionTarget.builder()
                .id("st-manual-1234567890123456789012")
                .domainId(DOMAIN_ID)
                .environmentId(ENV_ID)
                .projectId(CONSUMER_PROJ_ID)
                .subscriptionGrantCreationMode(SubscriptionGrantCreationMode.MANUAL)
                .applicableAssetTypes(List.of("*"))
                .build();
        SubscriptionTarget mismatchedTarget = SubscriptionTarget.builder()
                .id("st-redshift-12345678901234567890")
                .domainId(DOMAIN_ID)
                .environmentId(ENV_ID)
                .projectId(CONSUMER_PROJ_ID)
                .subscriptionGrantCreationMode(SubscriptionGrantCreationMode.AUTOMATIC)
                .applicableAssetTypes(List.of("amazon.datazone.RedshiftTableAssetType"))
                .build();

        when(mockTargetTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockTargetProjIndex);
        SdkIterable<Page<SubscriptionTarget>> targetPages = mock(SdkIterable.class);
        when(mockTargetProjIndex.query(any(QueryEnhancedRequest.class))).thenReturn(targetPages);
        when(targetPages.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(autoMatchingTarget, manualTarget, mismatchedTarget))).iterator());

        APIGatewayProxyResponseEvent acceptResp = acceptHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", createdReq.getId()))
                .withBody("{\"decisionComment\":\"Approved for BI analytics\"}"));

        assertEquals(200, acceptResp.getStatusCode());
        ArgumentCaptor<Subscription> subCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(mockSubTable).putItem(subCaptor.capture());
        Subscription provisioned = subCaptor.getValue();
        assertEquals(SubscriptionStatus.APPROVED, provisioned.getStatus());
        assertEquals(CONSUMER_PROJ_ID, provisioned.getOwningProjectId());
        assertEquals(PRODUCER_PROJ_ID, provisioned.getApproverProjectId());
        assertEquals(LISTING_ID, provisioned.getSubscribedListingId());
        assertEquals(createdReq.getId(), provisioned.getSubscriptionRequestId());

        assertEquals(SubscriptionRequestStatus.ACCEPTED, createdReq.getStatus());
        assertEquals(provisioned.getId(), createdReq.getExistingSubscriptionId());

        ArgumentCaptor<SubscriptionGrant> grantCaptor = ArgumentCaptor.forClass(SubscriptionGrant.class);
        verify(mockGrantTable, times(1)).putItem(grantCaptor.capture());
        SubscriptionGrant autoGrant = grantCaptor.getValue();
        assertEquals(provisioned.getId(), autoGrant.getSubscriptionId());
        assertEquals(TARGET_ID, autoGrant.getSubscriptionTargetId());
        assertEquals(ENV_ID, autoGrant.getEnvironmentId());
        assertEquals(SubscriptionGrantOverallStatus.COMPLETED, autoGrant.getStatus());
        assertEquals(SubscriptionGrantStatus.GRANTED, autoGrant.getAssets().get(0).getStatus());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateSubscriptionRequestRejectsSelfSubscriptionAndDuplicatePending() {
        CreateSubscriptionRequest createHandler = new CreateSubscriptionRequest(
                mockReqTable, mockSubTable, mockAssetTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PRODUCER_PROJ_ID).build()))
                .thenReturn(Project.builder().id(PRODUCER_PROJ_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(CONSUMER_PROJ_ID).build()))
                .thenReturn(Project.builder().id(CONSUMER_PROJ_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        Asset listedAsset = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .owningProjectId(PRODUCER_PROJ_ID)
                .listingId(LISTING_ID)
                .listing(AssetListingDetails.builder().listingId(LISTING_ID).listingStatus(ListingStatus.ACTIVE).build())
                .build();

        when(mockAssetTable.index(Constants.GSI_BY_LISTING_ID)).thenReturn(mockAssetListingIndex);
        SdkIterable<Page<Asset>> assetPages = mock(SdkIterable.class);
        when(mockAssetListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(assetPages);
        when(assetPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(listedAsset))).iterator(),
                Collections.singletonList(Page.create(List.of(listedAsset))).iterator());

        // 1. Self-subscription (producer tries to subscribe to its own listing) -> 409
        String selfBody = String.format(
                "{\"requestReason\":\"Self\",\"subscribedListings\":[{\"identifier\":\"%s\"}],"
                        + "\"subscribedPrincipals\":[{\"project\":{\"identifier\":\"%s\"}}]}",
                LISTING_ID, PRODUCER_PROJ_ID);
        APIGatewayProxyResponseEvent selfResp = createHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(selfBody));
        assertEquals(409, selfResp.getStatusCode());
        assertTrue(selfResp.getBody().contains("own listing"));

        // 2. Duplicate PENDING request for same (consumerProject, listingId) -> 409
        when(mockReqTable.index(Constants.GSI_BY_REQUESTER_PROJECT)).thenReturn(mockReqRequesterIndex);
        SdkIterable<Page<SubscriptionRequest>> pendingPages = mock(SdkIterable.class);
        when(mockReqRequesterIndex.query(any(QueryEnhancedRequest.class))).thenReturn(pendingPages);
        when(pendingPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                SubscriptionRequest.builder()
                        .id(SUB_REQ_ID)
                        .primaryListingId(LISTING_ID)
                        .requesterProjectId(CONSUMER_PROJ_ID)
                        .status(SubscriptionRequestStatus.PENDING)
                        .build()))).iterator());

        String dupBody = String.format(
                "{\"requestReason\":\"Duplicate\",\"subscribedListings\":[{\"identifier\":\"%s\"}],"
                        + "\"subscribedPrincipals\":[{\"project\":{\"identifier\":\"%s\"}}]}",
                LISTING_ID, CONSUMER_PROJ_ID);
        APIGatewayProxyResponseEvent dupResp = createHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(dupBody));
        assertEquals(409, dupResp.getStatusCode());
        assertTrue(dupResp.getBody().contains("PENDING"));
        verify(mockReqTable, never()).putItem(any(SubscriptionRequest.class));
    }

    @Test
    void testRejectSubscriptionRequestAndPreventDoubleDecision() {
        RejectSubscriptionRequest rejectHandler = new RejectSubscriptionRequest(mockReqTable, mapper);

        SubscriptionRequest pending = SubscriptionRequest.builder()
                .id(SUB_REQ_ID)
                .domainId(DOMAIN_ID)
                .status(SubscriptionRequestStatus.PENDING)
                .build();
        when(mockReqTable.getItem(any(Key.class))).thenReturn(pending);

        APIGatewayProxyResponseEvent first = rejectHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_REQ_ID))
                .withBody("{\"decisionComment\":\"Contains PII\"}"));
        assertEquals(200, first.getStatusCode());
        assertEquals(SubscriptionRequestStatus.REJECTED, pending.getStatus());

        // Second reject fails with 409
        APIGatewayProxyResponseEvent second = rejectHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_REQ_ID)));
        assertEquals(409, second.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCancelAndRevokeSubscriptionLifecycleAndGrantRevocation() {
        Subscription approved = Subscription.builder()
                .id(SUB_ID)
                .domainId(DOMAIN_ID)
                .status(SubscriptionStatus.APPROVED)
                .subscribedListing(SubscribedListing.builder().id(LISTING_ID).name("orders").build())
                .subscribedPrincipal(SubscribedPrincipal.builder().project(SubscribedProject.builder().id(CONSUMER_PROJ_ID).build()).build())
                .build();
        when(mockSubTable.getItem(any(Key.class))).thenReturn(approved);

        // 1. Revoke with retainPermissions = true -> does NOT revoke grants
        RevokeSubscription revokeHandler = new RevokeSubscription(mockSubTable, mockGrantTable, mapper);
        APIGatewayProxyResponseEvent revokeRetainResp = revokeHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_ID))
                .withBody("{\"retainPermissions\":true}"));
        assertEquals(200, revokeRetainResp.getStatusCode());
        assertEquals(SubscriptionStatus.REVOKED, approved.getStatus());
        assertTrue(approved.getRetainPermissions());
        verify(mockGrantTable, never()).putItem(any(SubscriptionGrant.class));

        // 2. Attempting to cancel an already REVOKED subscription returns 409
        CancelSubscription cancelHandler = new CancelSubscription(mockSubTable, mockGrantTable, mapper);
        APIGatewayProxyResponseEvent cancelAfterRevoke = cancelHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_ID)));
        assertEquals(409, cancelAfterRevoke.getStatusCode());

        // 3. Revoke with retainPermissions = false -> revokes linked SubscriptionGrant
        approved.setStatus(SubscriptionStatus.APPROVED);
        approved.setRetainPermissions(false);
        SubscriptionGrant activeGrant = SubscriptionGrant.builder()
                .id(GRANT_ID)
                .domainId(DOMAIN_ID)
                .subscriptionId(SUB_ID)
                .status(SubscriptionGrantOverallStatus.COMPLETED)
                .assets(List.of(SubscribedAsset.builder().assetId(ASSET_ID).status(SubscriptionGrantStatus.GRANTED).build()))
                .build();

        when(mockGrantTable.index(Constants.GSI_BY_SUBSCRIPTION)).thenReturn(mockGrantSubIndex);
        SdkIterable<Page<SubscriptionGrant>> grantPages = mock(SdkIterable.class);
        when(mockGrantSubIndex.query(any(QueryEnhancedRequest.class))).thenReturn(grantPages);
        when(grantPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(activeGrant))).iterator(),
                Collections.singletonList(Page.create(List.of(activeGrant))).iterator());

        APIGatewayProxyResponseEvent revokeNoRetain = revokeHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_ID))
                .withBody("{\"retainPermissions\":false}"));
        assertEquals(200, revokeNoRetain.getStatusCode());
        assertEquals(SubscriptionGrantStatus.REVOKED, activeGrant.getAssets().get(0).getStatus());

        // 4. Fresh APPROVED subscription cancelled -> also revokes linked SubscriptionGrant
        approved.setStatus(SubscriptionStatus.APPROVED);
        activeGrant.getAssets().get(0).setStatus(SubscriptionGrantStatus.GRANTED);
        APIGatewayProxyResponseEvent cancelOk = cancelHandler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_ID)));
        assertEquals(200, cancelOk.getStatusCode());
        assertEquals(SubscriptionStatus.CANCELLED, approved.getStatus());
        assertEquals(SubscriptionGrantStatus.REVOKED, activeGrant.getAssets().get(0).getStatus());
        verify(mockGrantTable, times(2)).putItem(any(SubscriptionGrant.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteSubscriptionTargetBlockedByActiveGrantAndSucceedsOnceRevoked() {
        DeleteSubscriptionTarget handler = new DeleteSubscriptionTarget(mockTargetTable, mockGrantTable, mapper);

        when(mockTargetTable.getItem(any(Key.class))).thenReturn(SubscriptionTarget.builder()
                .id(TARGET_ID).domainId(DOMAIN_ID).environmentId(ENV_ID).build());
        when(mockGrantTable.index(Constants.GSI_BY_TARGET)).thenReturn(mockGrantTargetIndex);

        // Active GRANTED grant blocks target deletion -> 409
        SdkIterable<Page<SubscriptionGrant>> activePages = mock(SdkIterable.class);
        when(mockGrantTargetIndex.query(any(QueryEnhancedRequest.class))).thenReturn(activePages);
        when(activePages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                SubscriptionGrant.builder()
                        .id(GRANT_ID)
                        .assets(List.of(SubscribedAsset.builder().assetId(ASSET_ID).status(SubscriptionGrantStatus.GRANTED).build()))
                        .build()))).iterator());

        APIGatewayProxyResponseEvent blocked = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID, "targetIdentifier", TARGET_ID)));
        assertEquals(409, blocked.getStatusCode());
        verify(mockTargetTable, never()).deleteItem(any(Key.class));

        // Once grant is REVOKED, target can be deleted -> 204
        SdkIterable<Page<SubscriptionGrant>> revokedPages = mock(SdkIterable.class);
        when(mockGrantTargetIndex.query(any(QueryEnhancedRequest.class))).thenReturn(revokedPages);
        when(revokedPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                SubscriptionGrant.builder()
                        .id(GRANT_ID)
                        .assets(List.of(SubscribedAsset.builder().assetId(ASSET_ID).status(SubscriptionGrantStatus.REVOKED).build()))
                        .build()))).iterator());

        APIGatewayProxyResponseEvent deleted = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID, "targetIdentifier", TARGET_ID)));
        assertEquals(204, deleted.getStatusCode());
        verify(mockTargetTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSubscriptionGrantCrudAndStatusTransitions() {
        // 1. CreateSubscriptionGrant with MANUAL target -> GRANT_PENDING / PENDING
        CreateSubscriptionGrant createGrant = new CreateSubscriptionGrant(
                mockGrantTable, mockSubTable, mockTargetTable, mockAssetTable, mockDomainTable, mockEnvTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).projectId(CONSUMER_PROJ_ID).status(EnvironmentStatus.ACTIVE).build());
        when(mockTargetTable.getItem(any(Key.class)))
                .thenReturn(SubscriptionTarget.builder()
                        .id(TARGET_ID)
                        .domainId(DOMAIN_ID)
                        .environmentId(ENV_ID)
                        .projectId(CONSUMER_PROJ_ID)
                        .subscriptionGrantCreationMode(SubscriptionGrantCreationMode.MANUAL)
                        .applicableAssetTypes(List.of("amazon.datazone.GlueTableAssetType"))
                        .build());

        Asset listedAsset = Asset.builder()
                .id(ASSET_ID)
                .revisionKey("LATEST")
                .revision("1")
                .domainId(DOMAIN_ID)
                .typeIdentifier("amazon.datazone.GlueTableAssetType")
                .listingId(LISTING_ID)
                .listing(AssetListingDetails.builder().listingId(LISTING_ID).listingRevision("1").listingStatus(ListingStatus.ACTIVE).build())
                .build();
        when(mockAssetTable.index(Constants.GSI_BY_LISTING_ID)).thenReturn(mockAssetListingIndex);
        SdkIterable<Page<Asset>> assetPages = mock(SdkIterable.class);
        when(mockAssetListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(assetPages);
        when(assetPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(listedAsset))).iterator());

        when(mockSubTable.index(Constants.GSI_BY_LISTING)).thenReturn(mockSubListingIndex);
        SdkIterable<Page<Subscription>> approvedSubs = mock(SdkIterable.class);
        when(mockSubListingIndex.query(any(QueryEnhancedRequest.class))).thenReturn(approvedSubs);
        when(approvedSubs.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                Subscription.builder().id(SUB_ID).owningProjectId(CONSUMER_PROJ_ID).status(SubscriptionStatus.APPROVED).build()))).iterator());

        String grantBody = String.format(
                "{\"environmentIdentifier\":\"%s\",\"subscriptionTargetIdentifier\":\"%s\","
                        + "\"grantedEntity\":{\"listing\":{\"identifier\":\"%s\",\"revision\":\"1\"}},"
                        + "\"assetTargetNames\":[{\"assetId\":\"%s\",\"targetName\":\"bi_sales_orders\"}]}",
                ENV_ID, TARGET_ID, LISTING_ID, ASSET_ID);

        APIGatewayProxyResponseEvent createResp = createGrant.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(grantBody));
        assertEquals(200, createResp.getStatusCode());

        ArgumentCaptor<SubscriptionGrant> captor = ArgumentCaptor.forClass(SubscriptionGrant.class);
        verify(mockGrantTable).putItem(captor.capture());
        SubscriptionGrant createdGrant = captor.getValue();
        assertEquals(SubscriptionGrantOverallStatus.PENDING, createdGrant.getStatus());
        assertEquals(SubscriptionGrantStatus.GRANT_PENDING, createdGrant.getAssets().get(0).getStatus());
        assertEquals("bi_sales_orders", createdGrant.getAssets().get(0).getTargetName());

        // 2. GetSubscriptionGrant
        GetSubscriptionGrant getGrant = new GetSubscriptionGrant(mockGrantTable, mapper);
        when(mockGrantTable.getItem(any(Key.class))).thenReturn(createdGrant);
        assertEquals(200, getGrant.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", createdGrant.getId()))).getStatusCode());

        // 3. UpdateSubscriptionGrantStatus: GRANT_PENDING -> GRANTED (overall COMPLETED)
        UpdateSubscriptionGrantStatus updateStatus = new UpdateSubscriptionGrantStatus(mockGrantTable, mapper);
        APIGatewayProxyResponseEvent grantedResp = updateStatus.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of(
                        "domainIdentifier", DOMAIN_ID,
                        "identifier", createdGrant.getId(),
                        "assetIdentifier", ASSET_ID))
                .withBody("{\"status\":\"GRANTED\",\"targetName\":\"bi_db.sales_orders\"}"));
        assertEquals(200, grantedResp.getStatusCode());
        assertEquals(SubscriptionGrantOverallStatus.COMPLETED, createdGrant.getStatus());
        assertEquals(SubscriptionGrantStatus.GRANTED, createdGrant.getAssets().get(0).getStatus());
        assertNotNull(createdGrant.getAssets().get(0).getGrantedTimestamp());

        // 4. UpdateSubscriptionGrantStatus: -> GRANT_FAILED with failureCause
        APIGatewayProxyResponseEvent failedResp = updateStatus.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of(
                        "domainIdentifier", DOMAIN_ID,
                        "identifier", createdGrant.getId(),
                        "assetIdentifier", ASSET_ID))
                .withBody("{\"status\":\"GRANT_FAILED\",\"failureCause\":{\"message\":\"Lake Formation permission denied\"}}"));
        assertEquals(200, failedResp.getStatusCode());
        assertEquals(SubscriptionGrantOverallStatus.GRANT_FAILED, createdGrant.getStatus());
        assertEquals("Lake Formation permission denied", createdGrant.getAssets().get(0).getFailureCause().getMessage());

        // 5. ListSubscriptionGrants
        ListSubscriptionGrants listGrants = new ListSubscriptionGrants(mockGrantTable, mockDomainTable, mapper);
        when(mockGrantTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockGrantDomainIndex);
        SdkIterable<Page<SubscriptionGrant>> listPages = mock(SdkIterable.class);
        when(mockGrantDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(listPages);
        when(listPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(createdGrant))).iterator());
        assertEquals(200, listGrants.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("subscriptionId", SUB_ID))).getStatusCode());

        // 6. DeleteSubscriptionGrant -> 200 with deleted grant body
        DeleteSubscriptionGrant deleteGrant = new DeleteSubscriptionGrant(mockGrantTable, mapper);
        APIGatewayProxyResponseEvent delResp = deleteGrant.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", createdGrant.getId())));
        assertEquals(200, delResp.getStatusCode());
        verify(mockGrantTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListSubscriptionsAndListSubscriptionRequests() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(DOMAIN_ID).build());

        ListSubscriptions listSubs = new ListSubscriptions(mockSubTable, mockDomainTable, mapper);
        when(mockSubTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockSubDomainIndex);
        SdkIterable<Page<Subscription>> subPages = mock(SdkIterable.class);
        when(mockSubDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(subPages);
        when(subPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Subscription>emptyList())).iterator());

        assertEquals(200, listSubs.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("owningProjectId", CONSUMER_PROJ_ID, "status", "APPROVED"))).getStatusCode());

        ListSubscriptionRequests listReqs = new ListSubscriptionRequests(mockReqTable, mockDomainTable, mapper);
        when(mockReqTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockReqDomainIndex);
        SdkIterable<Page<SubscriptionRequest>> reqPages = mock(SdkIterable.class);
        when(mockReqDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(reqPages);
        when(reqPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<SubscriptionRequest>emptyList())).iterator());

        assertEquals(200, listReqs.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("approverProjectId", PRODUCER_PROJ_ID, "status", "PENDING"))).getStatusCode());
    }
}
