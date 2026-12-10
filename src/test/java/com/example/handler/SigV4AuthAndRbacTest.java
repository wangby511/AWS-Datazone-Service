package com.example.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.*;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.DomainUnit.DomainUnitUserProperties;
import com.example.model.StatusEnums.*;
import com.example.model.UserProfile.IamUserProfileDetails;
import com.example.model.UserProfile.UserProfileDetails;
import com.example.utils.CallerContextUtils;
import com.example.utils.CallerContextUtils.AuthMode;
import com.example.utils.CallerContextUtils.AuthSource;
import com.example.utils.CallerContextUtils.CallerIdentity;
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
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SigV4AuthAndRbacTest {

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
    @Mock private DynamoDbIndex<UserProfile> mockUserKeyIndex;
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
    private static final String PROJ_ID = "proj-1234567890123456789012345678901";
    private static final String ROLE_ARN = "arn:aws:iam::123456789012:role/DataEngineerRole";
    private static final String ASSUMED_ROLE_SESSION_1 = "arn:aws:sts::123456789012:assumed-role/DataEngineerRole/alice-session";
    private static final String ASSUMED_ROLE_SESSION_2 = "arn:aws:sts::123456789012:assumed-role/DataEngineerRole/bob-session";
    private static final String OTHER_USER_ARN = "arn:aws:iam::123456789012:user/outsider";
    private static final String PROFILE_ID = "up-de-role-1";

    private EnvironmentDispatcher createDispatcher(AuthMode authMode) {
        return new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                mockUserProfileTable, mockProjectMembershipTable, mockDomainUnitTable,
                mockFormTypeTable, mockAssetTypeTable, mockGlossaryTable, mockGlossaryTermTable,
                mockDataProductTable, mockAssetFilterTable, mockIdempotencyTable, authMode, mapper);
    }

    private APIGatewayProxyRequestEvent withSigV4Identity(APIGatewayProxyRequestEvent req, String userArn, String accountId) {
        APIGatewayProxyRequestEvent.RequestIdentity identity = new APIGatewayProxyRequestEvent.RequestIdentity();
        identity.setUserArn(userArn);
        identity.setAccountId(accountId);
        APIGatewayProxyRequestEvent.ProxyRequestContext ctx = new APIGatewayProxyRequestEvent.ProxyRequestContext();
        ctx.setIdentity(identity);
        return req.withRequestContext(ctx);
    }

    @Test
    void testSigV4IdentityTakesPrecedenceOverSpoofedHeaderAndNormalizesAssumedRoleArn() {
        // 1. STS assumed-role ARN parsing
        assertEquals(ROLE_ARN, CallerContextUtils.normalizeAssumedRoleArn(ASSUMED_ROLE_SESSION_1));
        assertEquals("alice-session", CallerContextUtils.extractSessionName(ASSUMED_ROLE_SESSION_1));
        assertEquals("123456789012", CallerContextUtils.extractAccountId(ASSUMED_ROLE_SESSION_1));
        assertNull(CallerContextUtils.normalizeAssumedRoleArn(OTHER_USER_ARN));

        // 2. Anti-spoofing: verified SigV4 userArn ALWAYS overrides x-datazone-user-id header even in HYBRID mode
        APIGatewayProxyRequestEvent spoofed = withSigV4Identity(
                new APIGatewayProxyRequestEvent()
                        .withHeaders(Map.of(Constants.CALLER_USER_HEADER, "up-admin-spoof")),
                ASSUMED_ROLE_SESSION_1, "123456789012");
        CallerIdentity resolved = CallerContextUtils.resolveCallerIdentity(spoofed, AuthMode.HYBRID);
        assertEquals(AuthSource.IAM_SIGV4, resolved.authSource());
        assertEquals(ASSUMED_ROLE_SESSION_1, resolved.principalId());
        assertEquals(ROLE_ARN, resolved.canonicalRoleArn());
        assertEquals("alice-session", resolved.sessionName());
        assertEquals("123456789012", resolved.accountId());

        // 3. SIGV4_STRICT mode ignores header-only requests completely
        APIGatewayProxyRequestEvent headerOnly = new APIGatewayProxyRequestEvent()
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, "up-admin"));
        CallerIdentity strictResolved = CallerContextUtils.resolveCallerIdentity(headerOnly, AuthMode.SIGV4_STRICT);
        assertTrue(strictResolved.isSystem());
        assertFalse(strictResolved.isVerifiedSigV4());
    }

    @Test
    void testSigV4StrictModeBlocksUnauthenticatedAndHeaderOnlyRequestsAndLogsIamMetadata() {
        EnvironmentDispatcher strictDispatcher = createDispatcher(AuthMode.SIGV4_STRICT);

        // 1. Unauthenticated request rejected with 403 AccessDeniedException
        APIGatewayProxyResponseEvent unauthResp = strictDispatcher.handleRequest(
                new APIGatewayProxyRequestEvent().withHttpMethod("GET").withPath("/v2/domains/" + DOMAIN_ID),
                null);
        assertEquals(403, unauthResp.getStatusCode());
        assertEquals("AccessDeniedException", unauthResp.getHeaders().get(Constants.ERROR_TYPE_HEADER));
        assertNotNull(unauthResp.getHeaders().get(Constants.REQUEST_ID_HEADER));

        // 2. Header-only spoof attempt rejected with 403 in SIGV4_STRICT mode
        APIGatewayProxyResponseEvent headerSpoofResp = strictDispatcher.handleRequest(
                new APIGatewayProxyRequestEvent()
                        .withHttpMethod("GET")
                        .withPath("/v2/domains/" + DOMAIN_ID)
                        .withHeaders(Map.of(Constants.CALLER_USER_HEADER, PROFILE_ID)),
                null);
        assertEquals(403, headerSpoofResp.getStatusCode());

        // 3. Verified IAM SigV4 caller passes and emits authSource + callerAccountId + canonicalRoleArn in audit log
        when(mockDomainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build()))
                .thenReturn(Domain.builder().id(DOMAIN_ID).name("ProdDomain").status(DomainStatus.AVAILABLE).build());

        List<String> logs = new ArrayList<>();
        Context ctx = mock(Context.class);
        when(ctx.getAwsRequestId()).thenReturn("req-sigv4-001");
        when(ctx.getLogger()).thenReturn(new LambdaLogger() {
            @Override public void log(String message) { logs.add(message); }
            @Override public void log(byte[] message) { logs.add(new String(message)); }
        });

        APIGatewayProxyResponseEvent okResp = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent().withHttpMethod("GET").withPath("/v2/domains/" + DOMAIN_ID),
                        ASSUMED_ROLE_SESSION_1, "123456789012"),
                ctx);
        assertEquals(200, okResp.getStatusCode());
        assertEquals("req-sigv4-001", okResp.getHeaders().get(Constants.REQUEST_ID_HEADER));
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).contains("\"authSource\":\"IAM_SIGV4\""));
        assertTrue(logs.get(0).contains("\"callerAccountId\":\"123456789012\""));
        assertTrue(logs.get(0).contains("\"canonicalRoleArn\":\"" + ROLE_ARN + "\""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testEndToEndSigV4AssumedRoleResolvesUserProfileAndProjectMembershipRbac() throws Exception {
        EnvironmentDispatcher strictDispatcher = createDispatcher(AuthMode.SIGV4_STRICT);

        Domain domain = Domain.builder().id(DOMAIN_ID).name("Prod").status(DomainStatus.AVAILABLE).build();
        Project project = Project.builder().id(PROJ_ID).domainId(DOMAIN_ID).name("Analytics")
                .projectStatus(ProjectStatus.ACTIVE).build();
        when(mockDomainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build())).thenReturn(domain);
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJ_ID).build())).thenReturn(project);

        // Role UserProfile registered under canonical IAM Role ARN (not the ephemeral STS assumed-role ARN)
        UserProfile roleProfile = UserProfile.builder()
                .id(PROFILE_ID)
                .domainId(DOMAIN_ID)
                .type(UserProfileType.IAM)
                .status(UserProfileStatus.ACTIVATED)
                .userKey(DOMAIN_ID + "#" + ROLE_ARN)
                .details(UserProfileDetails.builder()
                        .iam(IamUserProfileDetails.builder().arn(ROLE_ARN).build())
                        .build())
                .build();

        when(mockUserProfileTable.index(Constants.GSI_BY_USER_KEY)).thenReturn(mockUserKeyIndex);
        QueryEnhancedRequest canonicalKeyQuery = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(DOMAIN_ID + "#" + ROLE_ARN).build()))
                .limit(1)
                .build();
        when(mockUserKeyIndex.query(any(QueryEnhancedRequest.class))).thenAnswer(inv -> {
            QueryEnhancedRequest req = inv.getArgument(0);
            SdkIterable<Page<UserProfile>> pages = mock(SdkIterable.class);
            List<UserProfile> items = canonicalKeyQuery.equals(req) ? List.of(roleProfile) : Collections.emptyList();
            when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(items)).iterator());
            return pages;
        });

        // Role holds PROJECT_CONTRIBUTOR (can CreateAsset, CANNOT DeleteProject which requires PROJECT_OWNER)
        lenient().when(mockProjectMembershipTable.getItem(Key.builder().partitionValue(PROJ_ID).sortValue("USER#" + PROFILE_ID).build()))
                .thenReturn(ProjectMembership.builder()
                        .projectId(PROJ_ID).memberKey("USER#" + PROFILE_ID).domainId(DOMAIN_ID)
                        .designation(UserDesignation.PROJECT_CONTRIBUTOR).build());
        lenient().when(mockProjectMembershipTable.getItem(Key.builder().partitionValue(PROJ_ID).sortValue("USER#" + ASSUMED_ROLE_SESSION_2).build()))
                .thenReturn(null);
        lenient().when(mockProjectMembershipTable.getItem(Key.builder().partitionValue(PROJ_ID).sortValue("USER#" + ROLE_ARN).build()))
                .thenReturn(null);

        // 1. Assumed-role SigV4 caller creates Asset -> 201 (resolved via canonical IAM Role ARN -> UserProfile -> ProjectMembership!)
        String assetBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJ_ID,
                "typeIdentifier", "amazon.datazone.GlueTableAssetType"));
        APIGatewayProxyResponseEvent createAssetResp = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent()
                                .withHttpMethod("POST")
                                .withPath("/v2/domains/" + DOMAIN_ID + "/assets")
                                .withBody(assetBody),
                        ASSUMED_ROLE_SESSION_1, "123456789012"),
                null);
        assertEquals(201, createAssetResp.getStatusCode());

        // 2. Same assumed-role SigV4 caller (CONTRIBUTOR) attempts DeleteProject (OWNER_ONLY) -> 403 AccessDeniedException
        APIGatewayProxyResponseEvent deleteProjDenied = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent()
                                .withHttpMethod("DELETE")
                                .withPath("/v2/domains/" + DOMAIN_ID + "/projects/" + PROJ_ID)
                                .withQueryStringParameters(Map.of("skipDeletionCheck", "true")),
                        ASSUMED_ROLE_SESSION_1, "123456789012"),
                null);
        assertEquals(403, deleteProjDenied.getStatusCode());

        // 3. Session-pinned IAM Role UserProfile blocks mismatched STS sessionName
        roleProfile.getDetails().getIam().setSessionName("alice-session");
        APIGatewayProxyResponseEvent wrongSessionDenied = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent()
                                .withHttpMethod("POST")
                                .withPath("/v2/domains/" + DOMAIN_ID + "/assets")
                                .withBody(assetBody),
                        ASSUMED_ROLE_SESSION_2, "123456789012"),
                null);
        assertEquals(403, wrongSessionDenied.getStatusCode());
    }

    @Test
    void testCreateDomainRecordsCanonicalRoleArnAsRootOwnerAndPersistsOwnershipAcrossStsSessions() {
        EnvironmentDispatcher strictDispatcher = createDispatcher(AuthMode.SIGV4_STRICT);

        // 1. Role creates Domain under session-1 -> root DomainUnit owner is stored as canonical IAM Role ARN
        String createBody = "{\"name\":\"GovDomain\",\"domainExecutionRole\":\"arn:aws:iam::123456789012:role/dz-exec\"}";
        APIGatewayProxyResponseEvent createResp = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent()
                                .withHttpMethod("POST")
                                .withPath("/v2/domains")
                                .withBody(createBody),
                        ASSUMED_ROLE_SESSION_1, "123456789012"),
                null);
        assertEquals(201, createResp.getStatusCode());

        ArgumentCaptor<Domain> domainCap = ArgumentCaptor.forClass(Domain.class);
        verify(mockDomainTable).putItem(domainCap.capture());
        Domain createdDomain = domainCap.getValue();

        ArgumentCaptor<DomainUnit> unitCap = ArgumentCaptor.forClass(DomainUnit.class);
        verify(mockDomainUnitTable).putItem(unitCap.capture());
        DomainUnit rootUnit = unitCap.getValue();
        assertEquals(1, rootUnit.getOwners().size());
        assertEquals(ROLE_ARN, rootUnit.getOwners().get(0).getUser().getUserId());

        // 2. Same role under a DIFFERENT STS session (session-2) can UpdateDomain -> 200
        when(mockDomainTable.getItem(Key.builder().partitionValue(createdDomain.getId()).build())).thenReturn(createdDomain);
        when(mockDomainUnitTable.getItem(Key.builder().partitionValue(rootUnit.getId()).build())).thenReturn(rootUnit);

        APIGatewayProxyResponseEvent updateBySameRole = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent()
                                .withHttpMethod("PUT")
                                .withPath("/v2/domains/" + createdDomain.getId())
                                .withBody("{\"description\":\"Updated across STS session\"}"),
                        ASSUMED_ROLE_SESSION_2, "123456789012"),
                null);
        assertEquals(200, updateBySameRole.getStatusCode());

        // 3. Different IAM principal attempting UpdateDomain -> 403 AccessDeniedException
        APIGatewayProxyResponseEvent updateByOutsider = strictDispatcher.handleRequest(
                withSigV4Identity(
                        new APIGatewayProxyRequestEvent()
                                .withHttpMethod("PUT")
                                .withPath("/v2/domains/" + createdDomain.getId())
                                .withBody("{\"description\":\"Unauthorized\"}"),
                        OTHER_USER_ARN, "123456789012"),
                null);
        assertEquals(403, updateByOutsider.getStatusCode());
    }
}
