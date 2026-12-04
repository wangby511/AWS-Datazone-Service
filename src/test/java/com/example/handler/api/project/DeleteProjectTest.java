package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Asset;
import com.example.model.DataSource;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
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
class DeleteProjectTest {

    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvironmentTable;
    @Mock
    private DynamoDbIndex<Environment> mockEnvironmentIndex;
    @Mock
    private DynamoDbTable<EnvironmentProfile> mockEnvProfileTable;
    @Mock
    private DynamoDbIndex<EnvironmentProfile> mockEnvProfileIndex;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetIndex;
    @Mock
    private DynamoDbTable<DataSource> mockDataSourceTable;
    @Mock
    private DynamoDbIndex<DataSource> mockDataSourceIndex;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockSubTargetTable;
    @Mock
    private DynamoDbIndex<SubscriptionTarget> mockSubTargetIndex;
    @Mock
    private DynamoDbTable<Subscription> mockSubscriptionTable;
    @Mock
    private DynamoDbIndex<Subscription> mockSubOwningIndex;
    @Mock
    private DynamoDbIndex<Subscription> mockSubApproverIndex;
    @Mock
    private DynamoDbTable<SubscriptionRequest> mockSubRequestTable;
    @Mock
    private DynamoDbIndex<SubscriptionRequest> mockReqRequesterIndex;
    @Mock
    private DynamoDbIndex<SubscriptionRequest> mockReqApproverIndex;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private DeleteProject handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String VALID_PROJECT_ID = "proj-1234567890123456789012345678901";

    @BeforeEach
    void setUp() {
        handler = new DeleteProject(
                mockProjectTable, mockEnvironmentTable, mockEnvProfileTable,
                mockAssetTable, mockDataSourceTable, mockSubTargetTable,
                mockSubscriptionTable, mockSubRequestTable, objectMapper);
    }

    @SuppressWarnings("unchecked")
    private <T> void stubIndex(DynamoDbTable<T> table, String indexName, DynamoDbIndex<T> index, List<T> items) {
        when(table.index(indexName)).thenReturn(index);
        SdkIterable<Page<T>> mockPages = mock(SdkIterable.class);
        when(index.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(items)).iterator());
    }

    private <T> void stubEmptyByProject(DynamoDbTable<T> table, DynamoDbIndex<T> index) {
        stubIndex(table, Constants.GSI_BY_PROJECT, index, Collections.emptyList());
    }

    private void stubNoActiveSubscriptionsOrPendingRequests() {
        stubIndex(mockSubscriptionTable, Constants.GSI_BY_OWNING_PROJECT, mockSubOwningIndex, Collections.emptyList());
        stubIndex(mockSubscriptionTable, Constants.GSI_BY_APPROVER_PROJECT, mockSubApproverIndex, Collections.emptyList());
        stubIndex(mockSubRequestTable, Constants.GSI_BY_REQUESTER_PROJECT, mockReqRequesterIndex, Collections.emptyList());
        stubIndex(mockSubRequestTable, Constants.GSI_BY_APPROVER_PROJECT, mockReqApproverIndex, Collections.emptyList());
    }

    @Test
    void testSuccessfulDeletionReturns202() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();

        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubNoActiveSubscriptionsOrPendingRequests();
        stubEmptyByProject(mockSubTargetTable, mockSubTargetIndex);
        stubEmptyByProject(mockDataSourceTable, mockDataSourceIndex);
        stubEmptyByProject(mockEnvironmentTable, mockEnvironmentIndex);
        stubEmptyByProject(mockEnvProfileTable, mockEnvProfileIndex);
        stubEmptyByProject(mockAssetTable, mockAssetIndex);

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID)));

        assertEquals(202, response.getStatusCode());
        verify(mockProjectTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testDeleteBlockedWith409WhenApprovedSubscriptionExists() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubIndex(mockSubscriptionTable, Constants.GSI_BY_OWNING_PROJECT, mockSubOwningIndex,
                List.of(Subscription.builder().id("sub-1").status(SubscriptionStatus.APPROVED).build()));

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID)));

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testDeleteBlockedWith409WhenPendingSubscriptionRequestExists() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubIndex(mockSubscriptionTable, Constants.GSI_BY_OWNING_PROJECT, mockSubOwningIndex, Collections.emptyList());
        stubIndex(mockSubscriptionTable, Constants.GSI_BY_APPROVER_PROJECT, mockSubApproverIndex, Collections.emptyList());
        stubIndex(mockSubRequestTable, Constants.GSI_BY_REQUESTER_PROJECT, mockReqRequesterIndex, Collections.emptyList());
        stubIndex(mockSubRequestTable, Constants.GSI_BY_APPROVER_PROJECT, mockReqApproverIndex,
                List.of(SubscriptionRequest.builder().id("sr-1").status(SubscriptionRequestStatus.PENDING).build()));

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID)));

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenSubscriptionTargetsExist() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubNoActiveSubscriptionsOrPendingRequests();

        SubscriptionTarget target = SubscriptionTarget.builder().id("st-1").projectId(VALID_PROJECT_ID).build();
        SdkIterable<Page<SubscriptionTarget>> targetPages = mock(SdkIterable.class);
        when(mockSubTargetTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockSubTargetIndex);
        when(mockSubTargetIndex.query(any(QueryEnhancedRequest.class))).thenReturn(targetPages);
        when(targetPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(target))).iterator());

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID)));

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenAssetsExist() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubNoActiveSubscriptionsOrPendingRequests();
        stubEmptyByProject(mockSubTargetTable, mockSubTargetIndex);
        stubEmptyByProject(mockDataSourceTable, mockDataSourceIndex);
        stubEmptyByProject(mockEnvironmentTable, mockEnvironmentIndex);
        stubEmptyByProject(mockEnvProfileTable, mockEnvProfileIndex);

        Asset asset = Asset.builder().id("asset-1").owningProjectId(VALID_PROJECT_ID).build();
        SdkIterable<Page<Asset>> assetPages = mock(SdkIterable.class);
        when(mockAssetTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockAssetIndex);
        when(mockAssetIndex.query(any(QueryEnhancedRequest.class))).thenReturn(assetPages);
        when(assetPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(asset))).iterator());

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID)));

        assertEquals(409, response.getStatusCode());
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testSkipDeletionCheckBypassesChildChecks() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true")));

        assertEquals(202, response.getStatusCode());
        verify(mockSubscriptionTable, never()).index(anyString());
        verify(mockSubRequestTable, never()).index(anyString());
        verify(mockSubTargetTable, never()).index(anyString());
        verify(mockDataSourceTable, never()).index(anyString());
        verify(mockEnvironmentTable, never()).index(anyString());
        verify(mockEnvProfileTable, never()).index(anyString());
        verify(mockAssetTable, never()).index(anyString());
        verify(mockProjectTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testProjectNotFoundReturns404() {
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID)));

        assertEquals(404, response.getStatusCode());
        assertTrue(response.getBody().contains("Project not found in this domain."));
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }
}
