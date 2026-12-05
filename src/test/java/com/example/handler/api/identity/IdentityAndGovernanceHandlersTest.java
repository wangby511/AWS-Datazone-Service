package com.example.handler.api.identity;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.handler.api.asset.CreateListingChangeSet;
import com.example.handler.api.domain.CreateDomain;
import com.example.handler.api.domainunit.*;
import com.example.handler.api.environment.CreateEnvironment;
import com.example.handler.api.environmentprofile.CreateEnvironmentProfile;
import com.example.handler.api.membership.*;
import com.example.handler.api.project.CreateProject;
import com.example.handler.api.project.ListProjects;
import com.example.handler.api.subscription.AcceptSubscriptionRequest;
import com.example.handler.api.subscription.CancelSubscription;
import com.example.handler.api.subscription.RejectSubscriptionRequest;
import com.example.handler.api.subscription.RevokeSubscription;
import com.example.handler.api.userprofile.*;
import com.example.model.*;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.DomainUnit.DomainUnitUserProperties;
import com.example.model.ProjectMembership.MemberDetails;
import com.example.model.ProjectMembership.UserDetails;
import com.example.model.StatusEnums.*;
import com.example.utils.IdUtils;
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
class IdentityAndGovernanceHandlersTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<DomainUnit> mockDomainUnitTable;
    @Mock
    private DynamoDbIndex<DomainUnit> mockDomainUnitParentIndex;
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbIndex<UserProfile> mockUserKeyIndex;
    @Mock
    private DynamoDbIndex<UserProfile> mockUserDomainIndex;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbIndex<Project> mockProjectDomainIndex;
    @Mock
    private DynamoDbIndex<Project> mockProjectDomainUnitIndex;
    @Mock
    private DynamoDbTable<ProjectMembership> mockMembershipTable;
    @Mock
    private DynamoDbIndex<ProjectMembership> mockMembershipMemberIndex;
    @Mock
    private DynamoDbTable<EnvironmentProfile> mockEnvProfileTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvTable;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbTable<SubscriptionRequest> mockSubReqTable;
    @Mock
    private DynamoDbTable<Subscription> mockSubTable;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockTargetTable;
    @Mock
    private DynamoDbTable<SubscriptionGrant> mockGrantTable;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String ROOT_UNIT_ID = "du-root-1234567890123456789012345678";
    private static final String CHILD_UNIT_ID = "du-sales-123456789012345678901234567";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String OWNER_USER_ID = "usr-owner-12345678901234567890123456";
    private static final String CONTRIB_USER_ID = "usr-contrib-123456789012345678901234";
    private static final String OUTSIDER_USER_ID = "usr-outsider-12345678901234567890123";
    private static final String ROLE_ARN = "arn:aws:iam::123456789012:role/DataZoneExecRole";

    @Test
    void testCreateDomainAutoProvisionsRootDomainUnit() {
        CreateDomain handler = new CreateDomain(mockDomainTable, mockDomainUnitTable, mapper);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withBody(String.format("{\"name\":\"Enterprise\",\"domainExecutionRole\":\"%s\"}", ROLE_ARN)));

        assertEquals(201, resp.getStatusCode());
        ArgumentCaptor<Domain> domainCap = ArgumentCaptor.forClass(Domain.class);
        verify(mockDomainTable).putItem(domainCap.capture());
        ArgumentCaptor<DomainUnit> unitCap = ArgumentCaptor.forClass(DomainUnit.class);
        verify(mockDomainUnitTable).putItem(unitCap.capture());

        Domain savedDomain = domainCap.getValue();
        DomainUnit rootUnit = unitCap.getValue();
        assertEquals(savedDomain.getRootDomainUnitId(), rootUnit.getId());
        assertEquals(savedDomain.getId(), rootUnit.getDomainId());
        assertEquals("root", rootUnit.getName());
        assertNull(rootUnit.getParentDomainUnitId());
        assertTrue(rootUnit.getAncestorDomainUnitIds().isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testUserProfileCreateGetUpdateSearchLifecycle() {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockUserProfileTable.index(Constants.GSI_BY_USER_KEY)).thenReturn(mockUserKeyIndex);

        SdkIterable<Page<UserProfile>> emptyKeyPages = mock(SdkIterable.class);
        when(mockUserKeyIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyKeyPages);
        when(emptyKeyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<UserProfile>emptyList())).iterator());

        CreateUserProfile create = new CreateUserProfile(mockUserProfileTable, mockDomainTable, mapper);
        String iamArn = "arn:aws:iam::123456789012:role/AnalystRole";
        APIGatewayProxyResponseEvent createResp = create.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"userIdentifier\":\"%s\",\"userType\":\"IAM_ROLE\"}", iamArn)));

        assertEquals(201, createResp.getStatusCode());
        ArgumentCaptor<UserProfile> cap = ArgumentCaptor.forClass(UserProfile.class);
        verify(mockUserProfileTable).putItem(cap.capture());
        UserProfile saved = cap.getValue();
        assertEquals(UserProfileType.IAM, saved.getType());
        assertEquals(UserProfileStatus.ASSIGNED, saved.getStatus());
        assertEquals(iamArn, saved.getDetails().getIam().getArn());

        // GetUserProfile by raw IAM ARN via GSI by-user-key
        SdkIterable<Page<UserProfile>> foundPages = mock(SdkIterable.class);
        when(mockUserKeyIndex.query(any(QueryEnhancedRequest.class))).thenReturn(foundPages);
        when(foundPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(saved))).iterator(),
                Collections.singletonList(Page.create(List.of(saved))).iterator());

        GetUserProfile get = new GetUserProfile(mockUserProfileTable, mapper);
        assertEquals(200, get.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "userIdentifier", iamArn))).getStatusCode());

        // UpdateUserProfile status -> ACTIVATED
        UpdateUserProfile update = new UpdateUserProfile(mockUserProfileTable, mockDomainTable, mapper);
        APIGatewayProxyResponseEvent updResp = update.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "userIdentifier", iamArn))
                .withBody("{\"status\":\"ACTIVATED\"}"));
        assertEquals(200, updResp.getStatusCode());
        assertEquals(UserProfileStatus.ACTIVATED, saved.getStatus());

        // SearchUserProfiles
        when(mockUserProfileTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockUserDomainIndex);
        SdkIterable<Page<UserProfile>> domainPages = mock(SdkIterable.class);
        when(mockUserDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(domainPages);
        when(domainPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(saved))).iterator());

        SearchUserProfiles search = new SearchUserProfiles(mockUserProfileTable, mockDomainTable, mapper);
        APIGatewayProxyResponseEvent searchResp = search.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"userType\":\"IAM_ROLE\",\"searchText\":\"Analyst\"}"));
        assertEquals(200, searchResp.getStatusCode());
        assertTrue(searchResp.getBody().contains(iamArn));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDomainUnitTreeDepthLimitOwnersAndDeletionGuards() {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).rootDomainUnitId(ROOT_UNIT_ID).status(DomainStatus.AVAILABLE).build());

        DomainUnit rootUnit = DomainUnit.builder()
                .id(ROOT_UNIT_ID).domainId(DOMAIN_ID).name("root").ancestorDomainUnitIds(List.of()).build();
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(ROOT_UNIT_ID).build())).thenReturn(rootUnit);
        when(mockDomainUnitTable.index(Constants.GSI_BY_PARENT)).thenReturn(mockDomainUnitParentIndex);
        SdkIterable<Page<DomainUnit>> emptyChildren = mock(SdkIterable.class);
        when(mockDomainUnitParentIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyChildren);
        when(emptyChildren.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DomainUnit>emptyList())).iterator());

        // 1. Create child unit under root
        CreateDomainUnit createUnit = new CreateDomainUnit(mockDomainUnitTable, mockDomainTable, mapper);
        APIGatewayProxyResponseEvent createResp = createUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"name\":\"Sales\",\"parentDomainUnitIdentifier\":\"%s\"}", ROOT_UNIT_ID)));
        assertEquals(201, createResp.getStatusCode());

        ArgumentCaptor<DomainUnit> unitCap = ArgumentCaptor.forClass(DomainUnit.class);
        verify(mockDomainUnitTable).putItem(unitCap.capture());
        DomainUnit salesUnit = unitCap.getValue();
        assertEquals(List.of(ROOT_UNIT_ID), salesUnit.getAncestorDomainUnitIds());

        // 2. Depth limit: parent already at depth 5 (4 ancestors) -> 400 (AWS DataZone max 5 levels)
        DomainUnit deepParent = DomainUnit.builder()
                .id(CHILD_UNIT_ID).domainId(DOMAIN_ID)
                .ancestorDomainUnitIds(List.of("l4", "l3", "l2", "l1")).build();
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(CHILD_UNIT_ID).build())).thenReturn(deepParent);
        APIGatewayProxyResponseEvent tooDeep = createUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"name\":\"TooDeep\",\"parentDomainUnitIdentifier\":\"%s\"}", CHILD_UNIT_ID)));
        assertEquals(400, tooDeep.getStatusCode());

        // 3. EntityOwner add/list/remove on DomainUnit
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(salesUnit.getId()).build())).thenReturn(salesUnit);
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OWNER_USER_ID).build()))
                .thenReturn(UserProfile.builder().id(OWNER_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build());

        AddEntityOwner addOwner = new AddEntityOwner(mockDomainUnitTable, mockDomainTable, mockUserProfileTable, mapper);
        assertEquals(201, addOwner.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "entityType", "DOMAIN_UNIT", "entityIdentifier", salesUnit.getId()))
                .withBody(String.format("{\"owner\":{\"user\":{\"userIdentifier\":\"%s\"}}}", OWNER_USER_ID))).getStatusCode());
        assertEquals(1, salesUnit.getOwners().size());

        ListEntityOwners listOwners = new ListEntityOwners(mockDomainUnitTable, mapper);
        APIGatewayProxyResponseEvent listResp = listOwners.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "entityType", "DOMAIN_UNIT", "entityIdentifier", salesUnit.getId())));
        assertEquals(200, listResp.getStatusCode());
        assertTrue(listResp.getBody().contains(OWNER_USER_ID));

        RemoveEntityOwner removeOwner = new RemoveEntityOwner(mockDomainUnitTable, mockUserProfileTable, mapper);
        assertEquals(204, removeOwner.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "entityType", "DOMAIN_UNIT", "entityIdentifier", salesUnit.getId()))
                .withBody(String.format("{\"owner\":{\"user\":{\"userIdentifier\":\"%s\"}}}", OWNER_USER_ID))).getStatusCode());
        assertTrue(salesUnit.getOwners().isEmpty());

        // 4. DeleteDomainUnit blocks root unit (409), blocks unit with projects (409), succeeds when empty (200)
        DeleteDomainUnit deleteUnit = new DeleteDomainUnit(mockDomainUnitTable, mockDomainTable, mockProjectTable, mapper);
        assertEquals(409, deleteUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ROOT_UNIT_ID))).getStatusCode());

        SdkIterable<Page<DomainUnit>> noChild1 = mock(SdkIterable.class);
        SdkIterable<Page<DomainUnit>> noChild2 = mock(SdkIterable.class);
        when(mockDomainUnitParentIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noChild1, noChild2);
        when(noChild1.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DomainUnit>emptyList())).iterator());
        when(noChild2.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DomainUnit>emptyList())).iterator());

        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN_UNIT)).thenReturn(mockProjectDomainUnitIndex);
        SdkIterable<Page<Project>> hasProj = mock(SdkIterable.class);
        SdkIterable<Page<Project>> noProj = mock(SdkIterable.class);
        when(mockProjectDomainUnitIndex.query(any(QueryEnhancedRequest.class))).thenReturn(hasProj, noProj);
        when(hasProj.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(Project.builder().id(PROJECT_ID).build()))).iterator());
        when(noProj.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Project>emptyList())).iterator());

        assertEquals(409, deleteUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", salesUnit.getId()))).getStatusCode());
        assertEquals(200, deleteUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", salesUnit.getId()))).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateProjectAutoAssignsOwnerAndDeleteMembershipProtectsLastOwner() {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).rootDomainUnitId(ROOT_UNIT_ID).status(DomainStatus.AVAILABLE).build());
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(CHILD_UNIT_ID).build()))
                .thenReturn(DomainUnit.builder().id(CHILD_UNIT_ID).domainId(DOMAIN_ID).build());
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectDomainIndex);
        SdkIterable<Page<Project>> noProjects = mock(SdkIterable.class);
        when(mockProjectDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noProjects);
        when(noProjects.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Project>emptyList())).iterator());

        UserProfile ownerProfile = UserProfile.builder().id(OWNER_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build();
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OWNER_USER_ID).build())).thenReturn(ownerProfile);

        CreateProject createProj = new CreateProject(
                mockProjectTable, mockDomainTable, mockDomainUnitTable, mockMembershipTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent projResp = createProj.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_USER_ID))
                .withBody(String.format("{\"name\":\"Sales Analytics\",\"domainUnitId\":\"%s\"}", CHILD_UNIT_ID)));

        assertEquals(201, projResp.getStatusCode());
        ArgumentCaptor<ProjectMembership> memCap = ArgumentCaptor.forClass(ProjectMembership.class);
        verify(mockMembershipTable).putItem(memCap.capture());
        ProjectMembership autoOwner = memCap.getValue();
        assertEquals(UserDesignation.PROJECT_OWNER, autoOwner.getDesignation());
        assertEquals(OWNER_USER_ID, autoOwner.getMemberDetails().getUser().getUserId());

        // Attempting to remove the last PROJECT_OWNER fails with 409
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(autoOwner.getProjectId()).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockMembershipTable.getItem(any(Key.class))).thenReturn(autoOwner);
        PageIterable<ProjectMembership> singleOwnerPage = mock(PageIterable.class);
        when(mockMembershipTable.query(any(QueryEnhancedRequest.class))).thenReturn(singleOwnerPage);
        when(singleOwnerPage.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(autoOwner))).iterator());

        DeleteProjectMembership delMember = new DeleteProjectMembership(
                mockMembershipTable, mockProjectTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent blocked = delMember.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", autoOwner.getProjectId()))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_USER_ID))
                .withBody(String.format("{\"member\":{\"userIdentifier\":\"%s\"}}", OWNER_USER_ID)));
        assertEquals(409, blocked.getStatusCode());
        verify(mockMembershipTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testMultiTenantRbacEnforcedOnPublishAndSubscriptionApproval() {
        UserProfile ownerProfile = UserProfile.builder().id(OWNER_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build();
        UserProfile contribProfile = UserProfile.builder().id(CONTRIB_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build();
        UserProfile outsiderProfile = UserProfile.builder().id(OUTSIDER_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build();

        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OWNER_USER_ID).build())).thenReturn(ownerProfile);
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(CONTRIB_USER_ID).build())).thenReturn(contribProfile);
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OUTSIDER_USER_ID).build())).thenReturn(outsiderProfile);

        ProjectMembership ownerMem = ProjectMembership.builder()
                .projectId(PROJECT_ID).memberKey(IdUtils.buildMemberKey(OWNER_USER_ID, null))
                .domainId(DOMAIN_ID).designation(UserDesignation.PROJECT_OWNER)
                .memberDetails(MemberDetails.builder().user(UserDetails.builder().userId(OWNER_USER_ID).build()).build())
                .build();
        ProjectMembership contribMem = ProjectMembership.builder()
                .projectId(PROJECT_ID).memberKey(IdUtils.buildMemberKey(CONTRIB_USER_ID, null))
                .domainId(DOMAIN_ID).designation(UserDesignation.PROJECT_CONTRIBUTOR)
                .memberDetails(MemberDetails.builder().user(UserDetails.builder().userId(CONTRIB_USER_ID).build()).build())
                .build();

        when(mockMembershipTable.getItem(Key.builder().partitionValue(PROJECT_ID).sortValue(IdUtils.buildMemberKey(OWNER_USER_ID, null)).build()))
                .thenReturn(ownerMem);
        when(mockMembershipTable.getItem(Key.builder().partitionValue(PROJECT_ID).sortValue(IdUtils.buildMemberKey(CONTRIB_USER_ID, null)).build()))
                .thenReturn(contribMem);
        when(mockMembershipTable.getItem(Key.builder().partitionValue(PROJECT_ID).sortValue(IdUtils.buildMemberKey(OUTSIDER_USER_ID, null)).build()))
                .thenReturn(null);

        // 1. CreateListingChangeSet: outsider -> 403; contributor -> 200
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        Asset asset = Asset.builder().id("asset-1").revisionKey("LATEST").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID).build();
        when(mockAssetTable.getItem(any(Key.class))).thenReturn(asset);

        CreateListingChangeSet publish = new CreateListingChangeSet(
                mockAssetTable, mockDomainTable, mockMembershipTable, mockUserProfileTable, mapper);
        String pubBody = "{\"action\":\"PUBLISH\",\"entityType\":\"ASSET\",\"entityIdentifier\":\"asset-1\"}";

        APIGatewayProxyResponseEvent outsiderPub = publish.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_USER_ID))
                .withBody(pubBody));
        assertEquals(403, outsiderPub.getStatusCode());
        assertEquals("AccessDeniedException", outsiderPub.getHeaders().get("x-amzn-ErrorType"));

        APIGatewayProxyResponseEvent contribPub = publish.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, CONTRIB_USER_ID))
                .withBody(pubBody));
        assertEquals(200, contribPub.getStatusCode());

        // 2. RejectSubscriptionRequest (and AcceptSubscriptionRequest): contributor -> 403; PROJECT_OWNER -> 200
        SubscriptionRequest subReq = SubscriptionRequest.builder()
                .id("sr-1").domainId(DOMAIN_ID).approverProjectId(PROJECT_ID).status(SubscriptionRequestStatus.PENDING).build();
        when(mockSubReqTable.getItem(any(Key.class))).thenReturn(subReq);

        RejectSubscriptionRequest reject = new RejectSubscriptionRequest(
                mockSubReqTable, mockMembershipTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent contribReject = reject.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "sr-1"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, CONTRIB_USER_ID)));
        assertEquals(403, contribReject.getStatusCode());

        APIGatewayProxyResponseEvent ownerReject = reject.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "sr-1"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_USER_ID))
                .withBody("{\"decisionComment\":\"Not approved\"}"));
        assertEquals(200, ownerReject.getStatusCode());
        assertEquals(OWNER_USER_ID, subReq.getReviewerId());

        // AcceptSubscriptionRequest also denies contributor -> 403
        subReq.setStatus(SubscriptionRequestStatus.PENDING);
        AcceptSubscriptionRequest accept = new AcceptSubscriptionRequest(
                mockSubReqTable, mockSubTable, mockTargetTable, mockGrantTable, mockAssetTable,
                mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent contribAccept = accept.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "sr-1"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, CONTRIB_USER_ID)));
        assertEquals(403, contribAccept.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testAuditFixes_CascadingDomainUnitOwnerListProjectsByUserNotAssignedAndFullProjectRbac() {
        // Fix #1: CreateDomain with authenticated caller assigns root DomainUnit initial owner
        CreateDomain createDomain = new CreateDomain(mockDomainTable, mockDomainUnitTable, mapper);
        assertEquals(201, createDomain.handle(new APIGatewayProxyRequestEvent()
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_USER_ID))
                .withBody(String.format("{\"name\":\"Org\",\"domainExecutionRole\":\"%s\"}", ROLE_ARN))).getStatusCode());
        ArgumentCaptor<DomainUnit> rootCap = ArgumentCaptor.forClass(DomainUnit.class);
        verify(mockDomainUnitTable).putItem(rootCap.capture());
        assertEquals(1, rootCap.getValue().getOwners().size());
        assertEquals(OWNER_USER_ID, rootCap.getValue().getOwners().get(0).getUser().getUserId());

        // Fix #5: Cascading DomainUnit Owner RBAC (root owner authorized on child; outsider -> 403; cannot remove root last owner -> 409)
        DomainUnit rootWithOwner = DomainUnit.builder()
                .id(ROOT_UNIT_ID).domainId(DOMAIN_ID).name("root")
                .ancestorDomainUnitIds(List.of())
                .owners(List.of(DomainUnitOwnerProperties.builder()
                        .user(DomainUnitUserProperties.builder().userId(OWNER_USER_ID).build()).build()))
                .build();
        DomainUnit childUnit = DomainUnit.builder()
                .id(CHILD_UNIT_ID).domainId(DOMAIN_ID).name("Sales")
                .parentDomainUnitId(ROOT_UNIT_ID)
                .ancestorDomainUnitIds(List.of(ROOT_UNIT_ID))
                .owners(List.of())
                .build();

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).rootDomainUnitId(ROOT_UNIT_ID).status(DomainStatus.AVAILABLE).build());
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(ROOT_UNIT_ID).build())).thenReturn(rootWithOwner);
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(CHILD_UNIT_ID).build())).thenReturn(childUnit);

        UserProfile ownerProfile = UserProfile.builder().id(OWNER_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build();
        UserProfile outsiderProfile = UserProfile.builder().id(OUTSIDER_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build();
        UserProfile unassignedProfile = UserProfile.builder().id(CONTRIB_USER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.NOT_ASSIGNED).build();
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OWNER_USER_ID).build())).thenReturn(ownerProfile);
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OUTSIDER_USER_ID).build())).thenReturn(outsiderProfile);
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(CONTRIB_USER_ID).build())).thenReturn(unassignedProfile);

        UpdateDomainUnit updateUnit = new UpdateDomainUnit(mockDomainUnitTable, mockDomainTable, mockUserProfileTable, mapper);
        // Outsider denied on childUnit because ancestor rootWithOwner has an owner
        assertEquals(403, updateUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", CHILD_UNIT_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_USER_ID))
                .withBody("{\"description\":\"Unauthorized\"}")).getStatusCode());
        // Root owner inherits authority on childUnit -> 200
        assertEquals(200, updateUnit.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", CHILD_UNIT_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_USER_ID))
                .withBody("{\"description\":\"Root owner updated\"}")).getStatusCode());

        // Cannot remove last owner of root DomainUnit -> 409
        RemoveEntityOwner removeOwner = new RemoveEntityOwner(mockDomainUnitTable, mockUserProfileTable, mockDomainTable, mapper);
        assertEquals(409, removeOwner.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "entityType", "DOMAIN_UNIT", "entityIdentifier", ROOT_UNIT_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_USER_ID))
                .withBody(String.format("{\"owner\":{\"user\":{\"userIdentifier\":\"%s\"}}}", OWNER_USER_ID))).getStatusCode());

        // Fix #2: ListProjects?userIdentifier=... filters via ProjectMembership GSI by-member
        ProjectMembership ownerMem = ProjectMembership.builder()
                .projectId(PROJECT_ID).memberKey(IdUtils.buildMemberKey(OWNER_USER_ID, null))
                .domainId(DOMAIN_ID).designation(UserDesignation.PROJECT_OWNER)
                .build();
        when(mockMembershipTable.index(Constants.GSI_BY_MEMBER)).thenReturn(mockMembershipMemberIndex);
        SdkIterable<Page<ProjectMembership>> memberPages = mock(SdkIterable.class);
        when(mockMembershipMemberIndex.query(any(QueryEnhancedRequest.class))).thenReturn(memberPages);
        when(memberPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(ownerMem))).iterator(),
                Collections.singletonList(Page.create(List.of(ownerMem))).iterator());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).name("Sales Proj").projectStatus(ProjectStatus.ACTIVE).build());

        ListProjects listProjects = new ListProjects(mockProjectTable, mockDomainTable, mockMembershipTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent byUserResp = listProjects.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("userIdentifier", OWNER_USER_ID)));
        assertEquals(200, byUserResp.getStatusCode());
        assertTrue(byUserResp.getBody().contains("Sales Proj"));

        // Fix #3: UpdateUserProfile(NOT_ASSIGNED) blocked when user is sole PROJECT_OWNER -> 409
        PageIterable<ProjectMembership> soleOwnerPage = mock(PageIterable.class);
        when(mockMembershipTable.query(any(QueryEnhancedRequest.class))).thenReturn(soleOwnerPage);
        when(soleOwnerPage.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(ownerMem))).iterator());

        UpdateUserProfile updateUser = new UpdateUserProfile(mockUserProfileTable, mockDomainTable, mockMembershipTable, mapper);
        assertEquals(409, updateUser.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "userIdentifier", OWNER_USER_ID))
                .withBody("{\"status\":\"NOT_ASSIGNED\"}")).getStatusCode());

        // Fix #3 + #4: NOT_ASSIGNED user denied on CreateEnvironment (403); outsider denied on CreateEnvironmentProfile, CancelSubscription, RevokeSubscription (403)
        CreateEnvironment createEnv = new CreateEnvironment(
                mockEnvTable, mockDomainTable, mockProjectTable, mockEnvProfileTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, createEnv.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, CONTRIB_USER_ID))
                .withBody(String.format("{\"name\":\"Dev\",\"projectIdentifier\":\"%s\",\"environmentConfigurationId\":\"cfg-1\"}", PROJECT_ID))).getStatusCode());

        CreateEnvironmentProfile createProfile = new CreateEnvironmentProfile(
                mockEnvProfileTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, createProfile.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_USER_ID))
                .withBody(String.format("{\"name\":\"Prof\",\"projectIdentifier\":\"%s\",\"environmentBlueprintIdentifier\":\"bp-1\"}", PROJECT_ID))).getStatusCode());

        Subscription sub = Subscription.builder()
                .id("sub-1").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID).approverProjectId("proj-prod")
                .status(SubscriptionStatus.APPROVED).build();
        when(mockSubTable.getItem(any(Key.class))).thenReturn(sub);

        CancelSubscription cancelSub = new CancelSubscription(mockSubTable, mockGrantTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, cancelSub.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "sub-1"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_USER_ID))).getStatusCode());

        RevokeSubscription revokeSub = new RevokeSubscription(mockSubTable, mockGrantTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, revokeSub.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "sub-1"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_USER_ID))).getStatusCode());
    }
}
