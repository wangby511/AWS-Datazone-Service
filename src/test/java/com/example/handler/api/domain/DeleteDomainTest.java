package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Asset;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeleteDomainTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbIndex<Project> mockProjectIndex;
    @Mock
    private DynamoDbTable<EnvironmentProfile> mockEnvProfileTable;
    @Mock
    private DynamoDbIndex<EnvironmentProfile> mockEnvProfileIndex;
    @Mock
    private DynamoDbTable<Environment> mockEnvironmentTable;
    @Mock
    private DynamoDbIndex<Environment> mockEnvironmentIndex;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetIndex;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private DeleteDomain handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";

    @BeforeEach
    void setUp() {
        handler = new DeleteDomain(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable, mockAssetTable, objectMapper);
    }

    @SuppressWarnings("unchecked")
    private <T> void stubEmptyIndexQuery(DynamoDbTable<T> table, DynamoDbIndex<T> index) {
        when(table.index(Constants.GSI_BY_DOMAIN)).thenReturn(index);
        SdkIterable<Page<T>> mockPages = mock(SdkIterable.class);
        when(index.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<T>emptyList())).iterator());
    }

    @Test
    void testSuccessfulDeletionWhenNoChildResourcesExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        stubEmptyIndexQuery(mockAssetTable, mockAssetIndex);
        stubEmptyIndexQuery(mockEnvironmentTable, mockEnvironmentIndex);
        stubEmptyIndexQuery(mockEnvProfileTable, mockEnvProfileIndex);
        stubEmptyIndexQuery(mockProjectTable, mockProjectIndex);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        assertTrue(response.getBody().contains("DELETING"));
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenAssetsExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetIndex);

        Asset asset = Asset.builder().id("asset-1").revisionKey(Constants.ASSET_REVISION_LATEST).domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Asset>> mockPages = mock(SdkIterable.class);
        when(mockAssetIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(asset))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenProjectsExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        stubEmptyIndexQuery(mockAssetTable, mockAssetIndex);
        stubEmptyIndexQuery(mockEnvironmentTable, mockEnvironmentIndex);
        stubEmptyIndexQuery(mockEnvProfileTable, mockEnvProfileIndex);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        Project child = Project.builder().id("proj-1").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(child))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCascadeDeleteRemovesAssetsEnvsProfilesProjectsAndDomain() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);

        Asset aLatest = Asset.builder().id("asset-1").revisionKey("LATEST").domainId(VALID_DOMAIN_ID).build();
        Asset aRev1 = Asset.builder().id("asset-1").revisionKey("REV#1").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Asset>> assetPages = mock(SdkIterable.class);
        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetIndex);
        when(mockAssetIndex.query(any(QueryEnhancedRequest.class))).thenReturn(assetPages);
        when(assetPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(aLatest, aRev1))).iterator());

        Environment env = Environment.builder().id("env-1").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Environment>> envPages = mock(SdkIterable.class);
        when(mockEnvironmentTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockEnvironmentIndex);
        when(mockEnvironmentIndex.query(any(QueryEnhancedRequest.class))).thenReturn(envPages);
        when(envPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(env))).iterator());

        EnvironmentProfile profile = EnvironmentProfile.builder().id("prof-1").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<EnvironmentProfile>> profilePages = mock(SdkIterable.class);
        when(mockEnvProfileTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockEnvProfileIndex);
        when(mockEnvProfileIndex.query(any(QueryEnhancedRequest.class))).thenReturn(profilePages);
        when(profilePages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(profile))).iterator());

        Project child1 = Project.builder().id("proj-1").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Project>> projectPages = mock(SdkIterable.class);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(projectPages);
        when(projectPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(child1))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("cascadeDelete", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockAssetTable, times(2)).deleteItem(any(Key.class));
        verify(mockEnvironmentTable, times(1)).deleteItem(any(Key.class));
        verify(mockEnvProfileTable, times(1)).deleteItem(any(Key.class));
        verify(mockProjectTable, times(1)).deleteItem(any(Key.class));
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testSkipDeletionCheckBypassesChildQueries() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockAssetTable, never()).index(anyString());
        verify(mockEnvironmentTable, never()).index(anyString());
        verify(mockEnvProfileTable, never()).index(anyString());
        verify(mockProjectTable, never()).index(anyString());
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testBothSkipAndCascadeReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true", "cascadeDelete", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testDeleteNotFoundReturns404() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
    }

    @Test
    void testInvalidIdentifierReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "bad-id"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid identifier format."));
    }
}
