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

        // 1. Blank or >128 char clientToken -> 400 ValidationException
        APIGatewayProxyResponseEvent blankTokenResp = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("POST")
                        .withPath("/v2/domains")
                        .withBody("{\"name\":\"Dom\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/r\",\"clientToken\":\"   \"}"),
                null);
        assertEquals(400, blankTokenResp.getStatusCode());
        assertEquals("ValidationException", blankTokenResp.getHeaders().get(Constants.ERROR_TYPE_HEADER));
        assertNotNull(blankTokenResp.getHeaders().get(Constants.REQUEST_ID_HEADER));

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
    }
}
