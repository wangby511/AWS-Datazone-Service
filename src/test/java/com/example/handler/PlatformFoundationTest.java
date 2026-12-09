package com.example.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.domain.DeleteDomain;
import com.example.handler.api.domain.UpdateDomain;
import com.example.handler.api.subscription.DeleteSubscriptionRequest;
import com.example.handler.api.subscription.UpdateSubscriptionGrantStatus;
import com.example.handler.api.subscription.UpdateSubscriptionRequest;
import com.example.handler.api.userprofile.CreateUserProfile;
import com.example.handler.api.userprofile.UpdateUserProfile;
import com.example.model.*;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.DomainUnit.DomainUnitUserProperties;
import com.example.model.StatusEnums.*;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlatformFoundationTest {

    @Mock private DynamoDbTable<Domain> mockDomainTable;
    @Mock private DynamoDbTable<Project> mockProjectTable;
    @Mock private DynamoDbTable<EnvironmentProfile> mockEnvProfileTable;
    @Mock private DynamoDbTable<Environment> mockEnvironmentTable;
    @Mock private DynamoDbTable<Asset> mockAssetTable;
    @Mock private DynamoDbTable<DataSource> mockDataSourceTable;
    @Mock private DynamoDbTable<DataSourceRun> mockDataSourceRunTable;
    @Mock private DynamoDbTable<SubscriptionTarget> mockSubTargetTable;
    @Mock private DynamoDbTable<SubscriptionRequest> mockSubRequestTable;
    @Mock private DynamoDbTable<Subscription> mockSubscriptionTable;
    @Mock private DynamoDbTable<SubscriptionGrant> mockSubGrantTable;
    @Mock private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock private DynamoDbTable<ProjectMembership> mockProjectMembershipTable;
    @Mock private DynamoDbTable<DomainUnit> mockDomainUnitTable;
    @Mock private DynamoDbTable<FormType> mockFormTypeTable;
    @Mock private DynamoDbTable<AssetType> mockAssetTypeTable;
    @Mock private DynamoDbTable<Glossary> mockGlossaryTable;
    @Mock private DynamoDbTable<GlossaryTerm> mockGlossaryTermTable;
    @Mock private DynamoDbTable<DataProduct> mockDataProductTable;
    @Mock private DynamoDbTable<AssetFilter> mockAssetFilterTable;
    @Mock private DynamoDbTable<IdempotencyRecord> mockIdempotencyTable;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String ROOT_UNIT_ID = "du-root-1234567890123456789012345678";
    private static final String PROJ_ID = "proj-1234567890123456789012345678901";
    private static final String ENV_ID = "env-12345678901234567890123456789012";
    private static final String ASSET_ID = "asset-123456789012345678901234567890";
    private static final String SUB_REQ_ID = "sr-123456789012345678901234567890123";
    private static final String GRANT_ID = "sg-123456789012345678901234567890123";
    private static final String OWNER_ID = "up-owner-1";
    private static final String OUTSIDER_ID = "up-outsider-1";
    private static final String DEACTIVATED_ID = "up-deactivated-1";

    private EnvironmentDispatcher createDispatcher() {
        return new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                mockUserProfileTable, mockProjectMembershipTable, mockDomainUnitTable,
                mockFormTypeTable, mockAssetTypeTable, mockGlossaryTable, mockGlossaryTermTable,
                mockDataProductTable, mockAssetFilterTable, mockIdempotencyTable, mapper);
    }

    @Test
    void testRequestIdHeaderPropagationAndStructuredAuditLogging() {
        EnvironmentDispatcher dispatcher = createDispatcher();

        // 1. Lambda Context awsRequestId propagates to 404 & logs structured JSON
        Context ctx = mock(Context.class);
        List<String> loggedLines = new ArrayList<>();
        LambdaLogger logger = new LambdaLogger() {
            @Override public void log(String message) { loggedLines.add(message); }
            @Override public void log(byte[] message) { loggedLines.add(new String(message)); }
        };
        when(ctx.getAwsRequestId()).thenReturn("req-lambda-abc-123");
        when(ctx.getLogger()).thenReturn(logger);

        APIGatewayProxyResponseEvent notFoundResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent().withHttpMethod("GET").withPath("/v2/unknown-endpoint"),
                ctx);
        assertEquals(404, notFoundResp.getStatusCode());
        assertEquals("req-lambda-abc-123", notFoundResp.getHeaders().get(Constants.REQUEST_ID_HEADER));
        assertEquals(1, loggedLines.size());
        assertTrue(loggedLines.get(0).contains("\"requestId\":\"req-lambda-abc-123\""));
        assertTrue(loggedLines.get(0).contains("\"statusCode\":404"));

        // 2. API Gateway requestContext.requestId fallback when Lambda Context is null
        APIGatewayProxyRequestEvent.ProxyRequestContext reqCtx = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        reqCtx.setRequestId("req-apigw-xyz-789");
        APIGatewayProxyResponseEvent methodNotAllowed = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("DELETE")
                        .withPath("/v2/domains")
                        .withRequestContext(reqCtx),
                null);
        assertEquals(405, methodNotAllowed.getStatusCode());
        assertEquals("req-apigw-xyz-789", methodNotAllowed.getHeaders().get(Constants.REQUEST_ID_HEADER));

        // 3. Random UUID fallback when neither Lambda Context nor API Gateway RequestId is present
        APIGatewayProxyResponseEvent nullReqResp = dispatcher.handleRequest(null, null);
        assertEquals(400, nullReqResp.getStatusCode());
        assertNotNull(nullReqResp.getHeaders().get(Constants.REQUEST_ID_HEADER));
        assertFalse(nullReqResp.getHeaders().get(Constants.REQUEST_ID_HEADER).isBlank());
    }

    @Test
    void testClientTokenIdempotencyReplayParameterMismatchValidationAndTtlExpiration() {
        EnvironmentDispatcher dispatcher = createDispatcher();

        // In-memory store backing mockIdempotencyTable
        Map<String, IdempotencyRecord> store = new HashMap<>();
        when(mockIdempotencyTable.getItem(any(Key.class))).thenAnswer(inv -> {
            Key k = inv.getArgument(0);
            return store.get(k.partitionKeyValue().s());
        });
        doAnswer(inv -> {
            IdempotencyRecord rec = inv.getArgument(0);
            store.put(rec.getTokenKey(), rec);
            return null;
        }).when(mockIdempotencyTable).putItem(any(IdempotencyRecord.class));

        // 1. Blank, whitespace-containing, or >128 char clientToken -> 400 ValidationException (AWS pattern [\x21-\x7E]{1,128})
        APIGatewayProxyResponseEvent blankTokenResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody("{\"name\":\"Dom\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/r\",\"clientToken\":\"   \"}"),
                null);
        assertEquals(400, blankTokenResp.getStatusCode());
        assertEquals("ValidationException", blankTokenResp.getHeaders().get(Constants.ERROR_TYPE_HEADER));
        assertNotNull(blankTokenResp.getHeaders().get(Constants.REQUEST_ID_HEADER));

        APIGatewayProxyResponseEvent spaceTokenResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody("{\"name\":\"Dom\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/r\",\"clientToken\":\"tok with space\"}"),
                null);
        assertEquals(400, spaceTokenResp.getStatusCode());

        String overLongToken = "x".repeat(129);
        APIGatewayProxyResponseEvent longTokenResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody("{\"name\":\"Dom\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/r\",\"clientToken\":\"" + overLongToken + "\"}"),
                null);
        assertEquals(400, longTokenResp.getStatusCode());

        // 2. Failed 4xx call with clientToken is NOT cached -> subsequent fixed call with same token succeeds
        APIGatewayProxyResponseEvent failedResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody("{\"name\":\"\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/r\",\"clientToken\":\"tok-retry-1\"}"),
                null);
        assertEquals(400, failedResp.getStatusCode());
        assertTrue(store.isEmpty(), "4xx responses must not be cached in IdempotencyRecord table");

        // 3. First valid POST /v2/domains with clientToken -> 201 + persisted with 24h TTL
        String bodyOrderA = "{\"name\":\"FinanceDomain\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/dz\",\"clientToken\":\"tok-retry-1\"}";
        APIGatewayProxyResponseEvent firstCreate = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody(bodyOrderA),
                null);
        assertEquals(201, firstCreate.getStatusCode());
        assertEquals(1, store.size());
        verify(mockDomainTable, times(1)).putItem(any(Domain.class));

        IdempotencyRecord savedRec = store.values().iterator().next();
        assertTrue(savedRec.getExpiresAt() > Instant.now().getEpochSecond() + 80_000L);

        // 4. Retry with same clientToken and semantically identical JSON (reordered keys!) -> exact 201 replay without re-executing handler
        String bodyOrderB = "{\"clientToken\":\"tok-retry-1\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/dz\",\"name\":\"FinanceDomain\"}";
        APIGatewayProxyResponseEvent replayCreate = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody(bodyOrderB),
                null);
        assertEquals(201, replayCreate.getStatusCode());
        assertEquals(firstCreate.getBody(), replayCreate.getBody());
        assertNotNull(replayCreate.getHeaders().get(Constants.REQUEST_ID_HEADER));
        assertNotEquals(firstCreate.getHeaders().get(Constants.REQUEST_ID_HEADER),
                replayCreate.getHeaders().get(Constants.REQUEST_ID_HEADER));
        verify(mockDomainTable, times(1)).putItem(any(Domain.class));

        // 5. Reuse same clientToken with DIFFERENT parameters -> 409 ConflictException
        String bodyDifferent = "{\"name\":\"DifferentDomain\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/dz\",\"clientToken\":\"tok-retry-1\"}";
        APIGatewayProxyResponseEvent mismatchResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody(bodyDifferent),
                null);
        assertEquals(409, mismatchResp.getStatusCode());
        assertEquals("ConflictException", mismatchResp.getHeaders().get(Constants.ERROR_TYPE_HEADER));
        verify(mockDomainTable, times(1)).putItem(any(Domain.class));

        // 6. Expired TTL record is treated as unseen -> re-executes cleanly
        savedRec.setExpiresAt(Instant.now().getEpochSecond() - 10);
        APIGatewayProxyResponseEvent afterExpiryResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody(bodyDifferent),
                null);
        assertEquals(201, afterExpiryResp.getStatusCode());
        verify(mockDomainTable, times(2)).putItem(any(Domain.class));

        // 7. Query-param clientToken on DELETE /v2/domains/{id}?clientToken=...&skipDeletionCheck=true (AWS DeleteDomain)
        when(mockDomainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build()))
                .thenReturn(Domain.builder().id(DOMAIN_ID).name("ToDelete").status(DomainStatus.AVAILABLE).build());
        APIGatewayProxyResponseEvent firstDelete = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("DELETE")
                        .withPath("/v2/domains/" + DOMAIN_ID)
                        .withQueryStringParameters(Map.of("clientToken", "del-tok-1", "skipDeletionCheck", "true")),
                null);
        assertEquals(202, firstDelete.getStatusCode());
        verify(mockDomainTable, times(1)).deleteItem(Key.builder().partitionValue(DOMAIN_ID).build());

        // Retry same DELETE + clientToken + same query params -> 202 replay without calling deleteItem again
        APIGatewayProxyResponseEvent replayDelete = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("DELETE")
                        .withPath("/v2/domains/" + DOMAIN_ID)
                        .withQueryStringParameters(Map.of("clientToken", "del-tok-1", "skipDeletionCheck", "true")),
                null);
        assertEquals(202, replayDelete.getStatusCode());
        assertEquals(firstDelete.getBody(), replayDelete.getBody());
        verify(mockDomainTable, times(1)).deleteItem(Key.builder().partitionValue(DOMAIN_ID).build());

        // Reuse same DELETE clientToken with DIFFERENT query params -> 409 ConflictException
        APIGatewayProxyResponseEvent mismatchDelete = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("DELETE")
                        .withPath("/v2/domains/" + DOMAIN_ID)
                        .withQueryStringParameters(Map.of("clientToken", "del-tok-1", "cascadeDelete", "true")),
                null);
        assertEquals(409, mismatchDelete.getStatusCode());
    }

    @Test
    void testGlobalInactiveUserGateAndHardenedRbacAcrossDomainAndSubscriptionHandlers() throws Exception {
        // 1. Global inactive-caller gate blocks DEACTIVATED caller even on read endpoints via EnvironmentDispatcher
        EnvironmentDispatcher dispatcher = createDispatcher();
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(DEACTIVATED_ID).build()))
                .thenReturn(UserProfile.builder()
                        .id(DEACTIVATED_ID).domainId(DOMAIN_ID).status(UserProfileStatus.DEACTIVATED).build());

        APIGatewayProxyResponseEvent deactivatedRead = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("GET")
                        .withPath("/v2/domains/" + DOMAIN_ID + "/assets/" + ASSET_ID)
                        .withHeaders(Map.of(Constants.CALLER_USER_HEADER, DEACTIVATED_ID)),
                null);
        assertEquals(403, deactivatedRead.getStatusCode());
        assertEquals("AccessDeniedException", deactivatedRead.getHeaders().get(Constants.ERROR_TYPE_HEADER));
        assertNotNull(deactivatedRead.getHeaders().get(Constants.REQUEST_ID_HEADER));
        verify(mockAssetTable, never()).getItem(any(Key.class));

        // 2. UpdateSubscriptionRequest & DeleteSubscriptionRequest enforce requester project membership
        SubscriptionRequest pendingReq = SubscriptionRequest.builder()
                .id(SUB_REQ_ID).domainId(DOMAIN_ID).requesterProjectId(PROJ_ID)
                .status(SubscriptionRequestStatus.PENDING).requestReason("Old").build();
        when(mockSubRequestTable.getItem(Key.builder().partitionValue(SUB_REQ_ID).build())).thenReturn(pendingReq);
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OWNER_ID).build()))
                .thenReturn(UserProfile.builder().id(OWNER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ACTIVATED).build());
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OUTSIDER_ID).build()))
                .thenReturn(UserProfile.builder().id(OUTSIDER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ACTIVATED).build());
        when(mockProjectMembershipTable.getItem(Key.builder().partitionValue(PROJ_ID).sortValue("USER#" + OWNER_ID).build()))
                .thenReturn(ProjectMembership.builder()
                        .projectId(PROJ_ID).memberKey("USER#" + OWNER_ID).domainId(DOMAIN_ID)
                        .designation(UserDesignation.PROJECT_CONTRIBUTOR).build());
        when(mockProjectMembershipTable.getItem(Key.builder().partitionValue(PROJ_ID).sortValue("USER#" + OUTSIDER_ID).build()))
                .thenReturn(null);

        UpdateSubscriptionRequest updateSubReq = new UpdateSubscriptionRequest(
                mockSubRequestTable, mockProjectMembershipTable, mockUserProfileTable, mapper);
        APIGatewayProxyResponseEvent outsiderUpdate = updateSubReq.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_REQ_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))
                .withBody("{\"requestReason\":\"Hijacked\"}"));
        assertEquals(403, outsiderUpdate.getStatusCode());

        APIGatewayProxyResponseEvent memberUpdate = updateSubReq.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_REQ_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_ID))
                .withBody("{\"requestReason\":\"Updated reason\"}"));
        assertEquals(200, memberUpdate.getStatusCode());
        assertEquals(OWNER_ID, pendingReq.getUpdatedBy());

        DeleteSubscriptionRequest deleteSubReq = new DeleteSubscriptionRequest(
                mockSubRequestTable, mockProjectMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, deleteSubReq.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_REQ_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))).getStatusCode());
        assertEquals(204, deleteSubReq.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", SUB_REQ_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_ID))).getStatusCode());

        // 3. UpdateSubscriptionGrantStatus enforces consumer environment project membership
        SubscriptionGrant grant = SubscriptionGrant.builder()
                .id(GRANT_ID).domainId(DOMAIN_ID).environmentId(ENV_ID)
                .assets(List.of(SubscribedAsset.builder().assetId(ASSET_ID).status(SubscriptionGrantStatus.GRANT_PENDING).build()))
                .build();
        when(mockSubGrantTable.getItem(Key.builder().partitionValue(GRANT_ID).build())).thenReturn(grant);
        when(mockEnvironmentTable.getItem(Key.builder().partitionValue(ENV_ID).build()))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).projectId(PROJ_ID).build());

        UpdateSubscriptionGrantStatus updateGrantStatus = new UpdateSubscriptionGrantStatus(
                mockSubGrantTable, mockEnvironmentTable, mockProjectMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, updateGrantStatus.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", GRANT_ID, "assetIdentifier", ASSET_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))
                .withBody("{\"status\":\"GRANTED\"}")).getStatusCode());
        APIGatewayProxyResponseEvent grantOk = updateGrantStatus.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", GRANT_ID, "assetIdentifier", ASSET_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_ID))
                .withBody("{\"status\":\"GRANTED\"}"));
        assertEquals(200, grantOk.getStatusCode());
        assertEquals(OWNER_ID, grant.getUpdatedBy());

        // 4. UpdateDomain, DeleteDomain, CreateUserProfile, UpdateUserProfile enforce Root DomainUnit Owner RBAC
        Domain domain = Domain.builder()
                .id(DOMAIN_ID).name("Core").status(DomainStatus.AVAILABLE).rootDomainUnitId(ROOT_UNIT_ID).build();
        DomainUnit rootUnit = DomainUnit.builder()
                .id(ROOT_UNIT_ID).domainId(DOMAIN_ID).name("root")
                .owners(List.of(DomainUnitOwnerProperties.builder()
                        .user(DomainUnitUserProperties.builder().userId(OWNER_ID).build()).build()))
                .build();
        when(mockDomainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build())).thenReturn(domain);
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(ROOT_UNIT_ID).build())).thenReturn(rootUnit);

        UpdateDomain updateDomain = new UpdateDomain(mockDomainTable, mockDomainUnitTable, mockUserProfileTable, mapper);
        assertEquals(403, updateDomain.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))
                .withBody("{\"description\":\"Unauthorized\"}")).getStatusCode());
        assertEquals(200, updateDomain.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_ID))
                .withBody("{\"description\":\"Authorized\"}")).getStatusCode());

        DeleteDomain deleteDomain = new DeleteDomain(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                mockUserProfileTable, mockProjectMembershipTable, mockDomainUnitTable,
                mockFormTypeTable, mockAssetTypeTable, mockGlossaryTable, mockGlossaryTermTable,
                mockDataProductTable, mockAssetFilterTable, mapper);
        assertEquals(403, deleteDomain.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))).getStatusCode());
        assertEquals(202, deleteDomain.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true"))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OWNER_ID))).getStatusCode());

        CreateUserProfile createProfile = new CreateUserProfile(
                mockUserProfileTable, mockDomainTable, mockDomainUnitTable, mapper);
        assertEquals(403, createProfile.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))
                .withBody("{\"userIdentifier\":\"alice@example.com\"}")).getStatusCode());

        UpdateUserProfile updateProfile = new UpdateUserProfile(
                mockUserProfileTable, mockDomainTable, mockProjectMembershipTable, mockDomainUnitTable, mapper);
        assertEquals(403, updateProfile.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "userIdentifier", OWNER_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))
                .withBody("{\"status\":\"DEACTIVATED\"}")).getStatusCode());
    }
}
