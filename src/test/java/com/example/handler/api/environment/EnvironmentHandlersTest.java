package com.example.handler.api.environment;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.DataSource;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.SubscriptionTarget;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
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
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EnvironmentHandlersTest {

    @Mock
    private DynamoDbTable<Environment> mockEnvTable;
    @Mock
    private DynamoDbIndex<Environment> mockEnvDomainIndex;
    @Mock
    private DynamoDbIndex<Environment> mockEnvProjectIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<EnvironmentProfile> mockProfileTable;
    @Mock
    private DynamoDbTable<DataSource> mockDataSourceTable;
    @Mock
    private DynamoDbIndex<DataSource> mockDataSourceEnvIndex;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockSubTargetTable;
    @Mock
    private DynamoDbIndex<SubscriptionTarget> mockSubTargetEnvIndex;
    @Mock
    private DynamoDbTable<SubscriptionGrant> mockSubGrantTable;
    @Mock
    private DynamoDbIndex<SubscriptionGrant> mockSubGrantEnvIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String PROFILE_ID = "prof-1234567890123456789012345678901";
    private static final String ENV_ID = "env-12345678901234567890123456789012";

    @Test
    @SuppressWarnings("unchecked")
    void testCreateEnvironmentInheritsProfileAttributesAndSucceeds() {
        CreateEnvironment handler = new CreateEnvironment(mockEnvTable, mockDomainTable, mockProjectTable, mockProfileTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProfileTable.getItem(any(Key.class)))
                .thenReturn(EnvironmentProfile.builder()
                        .id(PROFILE_ID)
                        .domainId(DOMAIN_ID)
                        .projectId(PROJECT_ID)
                        .environmentBlueprintId("bp-datalake")
                        .awsAccountId("111122223333")
                        .awsAccountRegion("us-west-2")
                        .build());

        when(mockEnvTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockEnvProjectIndex);
        SdkIterable<Page<Environment>> emptyPages = mock(SdkIterable.class);
        when(mockEnvProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Environment>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"Analytics Dev\",\"projectIdentifier\":\"%s\",\"environmentProfileIdentifier\":\"%s\",\"userParameters\":[{\"name\":\"glueDb\",\"value\":\"sales_db\"}]}",
                PROJECT_ID, PROFILE_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(201, resp.getStatusCode());
        ArgumentCaptor<Environment> captor = ArgumentCaptor.forClass(Environment.class);
        verify(mockEnvTable).putItem(captor.capture());

        Environment saved = captor.getValue();
        assertEquals(DOMAIN_ID, saved.getDomainId());
        assertEquals(PROJECT_ID, saved.getProjectId());
        assertEquals(PROFILE_ID, saved.getEnvironmentProfileId());
        assertEquals("bp-datalake", saved.getEnvironmentBlueprintId());
        assertEquals("111122223333", saved.getAwsAccountId());
        assertEquals("us-west-2", saved.getAwsAccountRegion());
        assertEquals(EnvironmentStatus.ACTIVE, saved.getStatus());
        assertEquals(1, saved.getUserParameters().size());
        assertEquals("glueDb", saved.getUserParameters().get(0).getName());
        assertNull(saved.getUserParameters().get(0).getKeyName());
        assertEquals("sales_db", saved.getUserParameters().get(0).getValue());
        assertFalse(resp.getBody().contains("keyName"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateEnvironmentV2WithConfigurationIdWithoutProfile() {
        CreateEnvironment handler = new CreateEnvironment(mockEnvTable, mockDomainTable, mockProjectTable, mockProfileTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).domainVersion("V2").status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        when(mockEnvTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockEnvProjectIndex);
        SdkIterable<Page<Environment>> emptyPages = mock(SdkIterable.class);
        when(mockEnvProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Environment>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"V2 Env\",\"projectIdentifier\":\"%s\",\"environmentConfigurationId\":\"cfg-datalake-v2\",\"environmentAccountIdentifier\":\"123456789012\",\"environmentAccountRegion\":\"us-east-1\"}",
                PROJECT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(201, resp.getStatusCode());
        verify(mockProfileTable, never()).getItem(any(Key.class));
        ArgumentCaptor<Environment> captor = ArgumentCaptor.forClass(Environment.class);
        verify(mockEnvTable).putItem(captor.capture());

        Environment saved = captor.getValue();
        assertNull(saved.getEnvironmentProfileId());
        assertEquals("cfg-datalake-v2", saved.getEnvironmentConfigurationId());
        assertEquals(EnvironmentStatus.ACTIVE, saved.getStatus());
    }

    @Test
    void testCreateEnvironmentMissingBothProfileAndConfigReturns400() {
        CreateEnvironment handler = new CreateEnvironment(mockEnvTable, mockDomainTable, mockProjectTable, mockProfileTable, mapper);

        String body = String.format("{\"name\":\"No Profile Or Config\",\"projectIdentifier\":\"%s\"}", PROJECT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(400, resp.getStatusCode());
        assertTrue(resp.getBody().contains("environmentProfileIdentifier or environmentConfigurationId"));
        verify(mockEnvTable, never()).putItem(any(Environment.class));
    }

    @Test
    void testCreateEnvironmentProfileBelongsToAnotherProjectReturns409() {
        CreateEnvironment handler = new CreateEnvironment(mockEnvTable, mockDomainTable, mockProjectTable, mockProfileTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProfileTable.getItem(any(Key.class)))
                .thenReturn(EnvironmentProfile.builder()
                        .id(PROFILE_ID)
                        .domainId(DOMAIN_ID)
                        .projectId("other-project-id")
                        .build());

        String body = String.format(
                "{\"name\":\"Analytics Dev\",\"projectIdentifier\":\"%s\",\"environmentProfileIdentifier\":\"%s\"}",
                PROJECT_ID, PROFILE_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(409, resp.getStatusCode());
        verify(mockEnvTable, never()).putItem(any(Environment.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCreateEnvironmentDuplicateNameInProjectReturns409() {
        CreateEnvironment handler = new CreateEnvironment(mockEnvTable, mockDomainTable, mockProjectTable, mockProfileTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProfileTable.getItem(any(Key.class)))
                .thenReturn(EnvironmentProfile.builder().id(PROFILE_ID).domainId(DOMAIN_ID).projectId(PROJECT_ID).build());

        when(mockEnvTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockEnvProjectIndex);
        SdkIterable<Page<Environment>> existingPages = mock(SdkIterable.class);
        when(mockEnvProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(existingPages);
        when(existingPages.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(Environment.builder().id("env-existing").name("Analytics Dev").build()))).iterator());

        String body = String.format(
                "{\"name\":\"Analytics Dev\",\"projectIdentifier\":\"%s\",\"environmentProfileIdentifier\":\"%s\"}",
                PROJECT_ID, PROFILE_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(409, resp.getStatusCode());
        verify(mockEnvTable, never()).putItem(any(Environment.class));
    }

    @Test
    void testGetEnvironmentSuccessAndDomainMismatch() {
        GetEnvironment handler = new GetEnvironment(mockEnvTable, mapper);
        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).name("Dev").build());

        assertEquals(200, handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID))).getStatusCode());

        assertEquals(404, handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "dzd-other", "identifier", ENV_ID))).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testUpdateEnvironmentSuccess() {
        UpdateEnvironment handler = new UpdateEnvironment(mockEnvTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder()
                        .id(ENV_ID)
                        .domainId(DOMAIN_ID)
                        .projectId(PROJECT_ID)
                        .name("Old Env")
                        .status(EnvironmentStatus.ACTIVE)
                        .build());
        when(mockEnvTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockEnvProjectIndex);

        SdkIterable<Page<Environment>> emptyPages = mock(SdkIterable.class);
        when(mockEnvProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Environment>emptyList())).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID))
                .withBody("{\"name\":\"New Env\",\"description\":\"Updated\",\"glossaryTerms\":[\"gt-1\"]}"));

        assertEquals(200, resp.getStatusCode());
        ArgumentCaptor<Environment> captor = ArgumentCaptor.forClass(Environment.class);
        verify(mockEnvTable).putItem(captor.capture());
        assertEquals("New Env", captor.getValue().getName());
        assertEquals("Updated", captor.getValue().getDescription());
        assertEquals(List.of("gt-1"), captor.getValue().getGlossaryTerms());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListEnvironmentsWithFiltersAndInvalidStatus() {
        ListEnvironments handler = new ListEnvironments(mockEnvTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(DOMAIN_ID).build());

        // Invalid status filter -> 400
        APIGatewayProxyResponseEvent badResp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("status", "BAD_STATUS")));
        assertEquals(400, badResp.getStatusCode());

        // Valid filters + nextToken -> 200
        when(mockEnvTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockEnvDomainIndex);
        SdkIterable<Page<Environment>> pages = mock(SdkIterable.class);
        when(mockEnvDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(pages);
        when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Environment>emptyList())).iterator());

        String token = PaginationUtils.encodeToken(Map.of(
                "domainId", AttributeValue.builder().s(DOMAIN_ID).build(),
                "id", AttributeValue.builder().s(ENV_ID).build()
        ));

        APIGatewayProxyResponseEvent okResp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of(
                        "projectIdentifier", PROJECT_ID,
                        "status", "ACTIVE",
                        "name", "Analytics",
                        "nextToken", token)));

        assertEquals(200, okResp.getStatusCode());
        ArgumentCaptor<QueryEnhancedRequest> captor = ArgumentCaptor.forClass(QueryEnhancedRequest.class);
        verify(mockEnvDomainIndex).query(captor.capture());
        assertNotNull(captor.getValue().filterExpression());
        assertEquals(ENV_ID, captor.getValue().exclusiveStartKey().get("id").s());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteEnvironmentBlockedByDataSourceTargetOrGrantAndSucceedsWhenEmpty() {
        DeleteEnvironment handler = new DeleteEnvironment(
                mockEnvTable, mockDataSourceTable, mockSubTargetTable, mockSubGrantTable, mapper);

        when(mockEnvTable.getItem(any(Key.class)))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).build());
        when(mockDataSourceTable.index(Constants.GSI_BY_ENVIRONMENT)).thenReturn(mockDataSourceEnvIndex);

        // Blocked by DataSource -> 409
        SdkIterable<Page<DataSource>> nonEmptyDs = mock(SdkIterable.class);
        when(mockDataSourceEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(nonEmptyDs);
        when(nonEmptyDs.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(DataSource.builder().id("ds-1").environmentId(ENV_ID).build()))).iterator());

        APIGatewayProxyResponseEvent blockedByDs = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID)));
        assertEquals(409, blockedByDs.getStatusCode());
        verify(mockEnvTable, never()).deleteItem(any(Key.class));

        // No DataSources, blocked by SubscriptionTarget -> 409
        SdkIterable<Page<DataSource>> emptyDs = mock(SdkIterable.class);
        when(mockDataSourceEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyDs);
        when(emptyDs.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DataSource>emptyList())).iterator());

        when(mockSubTargetTable.index(Constants.GSI_BY_ENVIRONMENT)).thenReturn(mockSubTargetEnvIndex);
        SdkIterable<Page<SubscriptionTarget>> nonEmptyTargets = mock(SdkIterable.class);
        when(mockSubTargetEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(nonEmptyTargets);
        when(nonEmptyTargets.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(SubscriptionTarget.builder().id("st-1").environmentId(ENV_ID).build()))).iterator());

        APIGatewayProxyResponseEvent blockedByTarget = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID)));
        assertEquals(409, blockedByTarget.getStatusCode());
        verify(mockEnvTable, never()).deleteItem(any(Key.class));

        // No DataSources/Targets, blocked by active SubscriptionGrant -> 409
        SdkIterable<Page<DataSource>> emptyDs2 = mock(SdkIterable.class);
        when(mockDataSourceEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyDs2);
        when(emptyDs2.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DataSource>emptyList())).iterator());

        SdkIterable<Page<SubscriptionTarget>> emptyTargets = mock(SdkIterable.class);
        when(mockSubTargetEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyTargets);
        when(emptyTargets.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<SubscriptionTarget>emptyList())).iterator());

        when(mockSubGrantTable.index(Constants.GSI_BY_ENVIRONMENT)).thenReturn(mockSubGrantEnvIndex);
        SdkIterable<Page<SubscriptionGrant>> activeGrants = mock(SdkIterable.class);
        when(mockSubGrantEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(activeGrants);
        when(activeGrants.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(SubscriptionGrant.builder()
                        .id("sg-1")
                        .environmentId(ENV_ID)
                        .assets(List.of(SubscribedAsset.builder().assetId("asset-1").status(SubscriptionGrantStatus.GRANTED).build()))
                        .build()))).iterator());

        APIGatewayProxyResponseEvent blockedByGrant = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID)));
        assertEquals(409, blockedByGrant.getStatusCode());
        verify(mockEnvTable, never()).deleteItem(any(Key.class));

        // Only REVOKED grant remains -> 204
        SdkIterable<Page<DataSource>> emptyDs3 = mock(SdkIterable.class);
        when(mockDataSourceEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyDs3);
        when(emptyDs3.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<DataSource>emptyList())).iterator());

        SdkIterable<Page<SubscriptionTarget>> emptyTargets2 = mock(SdkIterable.class);
        when(mockSubTargetEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyTargets2);
        when(emptyTargets2.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<SubscriptionTarget>emptyList())).iterator());

        SdkIterable<Page<SubscriptionGrant>> revokedGrants = mock(SdkIterable.class);
        when(mockSubGrantEnvIndex.query(any(QueryEnhancedRequest.class))).thenReturn(revokedGrants);
        when(revokedGrants.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(SubscriptionGrant.builder()
                        .id("sg-1")
                        .environmentId(ENV_ID)
                        .assets(List.of(SubscribedAsset.builder().assetId("asset-1").status(SubscriptionGrantStatus.REVOKED).build()))
                        .build()))).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", ENV_ID)));

        assertEquals(204, resp.getStatusCode());
        verify(mockEnvTable, times(1)).deleteItem(any(Key.class));
    }
}
