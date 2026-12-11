package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.AssetType;
import com.example.model.DataProduct;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Notification;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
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
    @Mock
    private DynamoDbTable<DataSource> mockDataSourceTable;
    @Mock
    private DynamoDbIndex<DataSource> mockDataSourceIndex;
    @Mock
    private DynamoDbTable<DataSourceRun> mockDataSourceRunTable;
    @Mock
    private DynamoDbIndex<DataSourceRun> mockDataSourceRunIndex;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockSubTargetTable;
    @Mock
    private DynamoDbIndex<SubscriptionTarget> mockSubTargetIndex;
    @Mock
    private DynamoDbTable<SubscriptionRequest> mockSubRequestTable;
    @Mock
    private DynamoDbIndex<SubscriptionRequest> mockSubRequestIndex;
    @Mock
    private DynamoDbTable<Subscription> mockSubscriptionTable;
    @Mock
    private DynamoDbIndex<Subscription> mockSubscriptionIndex;
    @Mock
    private DynamoDbTable<SubscriptionGrant> mockSubGrantTable;
    @Mock
    private DynamoDbIndex<SubscriptionGrant> mockSubGrantIndex;
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbIndex<UserProfile> mockUserProfileIndex;
    @Mock
    private DynamoDbTable<ProjectMembership> mockProjectMembershipTable;
    @Mock
    private DynamoDbIndex<ProjectMembership> mockProjectMembershipIndex;
    @Mock
    private DynamoDbTable<DomainUnit> mockDomainUnitTable;
    @Mock
    private DynamoDbIndex<DomainUnit> mockDomainUnitIndex;
    @Mock
    private DynamoDbTable<FormType> mockFormTypeTable;
    @Mock
    private DynamoDbIndex<FormType> mockFormTypeIndex;
    @Mock
    private DynamoDbTable<AssetType> mockAssetTypeTable;
    @Mock
    private DynamoDbIndex<AssetType> mockAssetTypeIndex;
    @Mock
    private DynamoDbTable<Glossary> mockGlossaryTable;
    @Mock
    private DynamoDbIndex<Glossary> mockGlossaryIndex;
    @Mock
    private DynamoDbTable<GlossaryTerm> mockGlossaryTermTable;
    @Mock
    private DynamoDbIndex<GlossaryTerm> mockGlossaryTermIndex;
    @Mock
    private DynamoDbTable<DataProduct> mockDataProductTable;
    @Mock
    private DynamoDbIndex<DataProduct> mockDataProductIndex;
    @Mock
    private DynamoDbTable<AssetFilter> mockAssetFilterTable;
    @Mock
    private DynamoDbIndex<AssetFilter> mockAssetFilterIndex;
    @Mock
    private DynamoDbTable<Notification> mockNotificationTable;
    @Mock
    private DynamoDbIndex<Notification> mockNotificationIndex;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private DeleteDomain handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String ROOT_UNIT_ID = "du-root-1234567890123456789012345678";

    @BeforeEach
    void setUp() {
        handler = new DeleteDomain(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                mockUserProfileTable, mockProjectMembershipTable, mockDomainUnitTable,
                mockFormTypeTable, mockAssetTypeTable, mockGlossaryTable, mockGlossaryTermTable,
                mockDataProductTable, mockAssetFilterTable, mockNotificationTable, objectMapper);
    }

    @SuppressWarnings("unchecked")
    private <T> void stubIndexQuery(DynamoDbTable<T> table, DynamoDbIndex<T> index, List<T> items) {
        when(table.index(Constants.GSI_BY_DOMAIN)).thenReturn(index);
        SdkIterable<Page<T>> mockPages = mock(SdkIterable.class);
        when(index.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(items)).iterator());
    }

    @Test
    void testSuccessfulDeletionWhenNoChildResourcesExistAndAutoCleansRootUnit() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).rootDomainUnitId(ROOT_UNIT_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        stubIndexQuery(mockSubGrantTable, mockSubGrantIndex, Collections.emptyList());
        stubIndexQuery(mockSubscriptionTable, mockSubscriptionIndex, Collections.emptyList());
        stubIndexQuery(mockSubRequestTable, mockSubRequestIndex, Collections.emptyList());
        stubIndexQuery(mockSubTargetTable, mockSubTargetIndex, Collections.emptyList());
        stubIndexQuery(mockDataSourceTable, mockDataSourceIndex, Collections.emptyList());
        stubIndexQuery(mockAssetTable, mockAssetIndex, Collections.emptyList());
        stubIndexQuery(mockDataProductTable, mockDataProductIndex, Collections.emptyList());
        stubIndexQuery(mockAssetFilterTable, mockAssetFilterIndex, Collections.emptyList());
        stubIndexQuery(mockGlossaryTermTable, mockGlossaryTermIndex, Collections.emptyList());
        stubIndexQuery(mockGlossaryTable, mockGlossaryIndex, Collections.emptyList());
        stubIndexQuery(mockAssetTypeTable, mockAssetTypeIndex, Collections.emptyList());
        stubIndexQuery(mockFormTypeTable, mockFormTypeIndex, Collections.emptyList());
        stubIndexQuery(mockEnvironmentTable, mockEnvironmentIndex, Collections.emptyList());
        stubIndexQuery(mockEnvProfileTable, mockEnvProfileIndex, Collections.emptyList());
        stubIndexQuery(mockProjectTable, mockProjectIndex, Collections.emptyList());
        // Only the auto-created root unit and a domain UserProfile exist -> allowed and auto-cleaned
        stubIndexQuery(mockDomainUnitTable, mockDomainUnitIndex,
                List.of(DomainUnit.builder().id(ROOT_UNIT_ID).domainId(VALID_DOMAIN_ID).name("root").build()));
        stubIndexQuery(mockUserProfileTable, mockUserProfileIndex,
                List.of(UserProfile.builder().id("u-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockNotificationTable, mockNotificationIndex,
                List.of(Notification.builder().id("notif-1").domainIdentifier(VALID_DOMAIN_ID).build()));

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID)));

        assertEquals(202, response.getStatusCode());
        assertTrue(response.getBody().contains("DELETING"));
        verify(mockDomainUnitTable, times(1)).deleteItem(Key.builder().partitionValue(ROOT_UNIT_ID).build());
        verify(mockUserProfileTable, times(1)).deleteItem(Key.builder().partitionValue("u-1").build());
        verify(mockNotificationTable, times(1)).deleteItem(Key.builder().partitionValue("notif-1").build());
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testDeleteBlockedWith409WhenSubscriptionGrantsExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        stubIndexQuery(mockSubGrantTable, mockSubGrantIndex,
                List.of(SubscriptionGrant.builder().id("sg-1").domainId(VALID_DOMAIN_ID).build()));

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID)));

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testDeleteBlockedWith409WhenSubscriptionsExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        stubIndexQuery(mockSubGrantTable, mockSubGrantIndex, Collections.emptyList());
        stubIndexQuery(mockSubscriptionTable, mockSubscriptionIndex,
                List.of(Subscription.builder().id("sub-1").domainId(VALID_DOMAIN_ID).build()));

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID)));

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testCascadeDeleteRemovesEntire20TableHierarchy() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).rootDomainUnitId(ROOT_UNIT_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);

        stubIndexQuery(mockSubGrantTable, mockSubGrantIndex,
                List.of(SubscriptionGrant.builder().id("sg-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockSubscriptionTable, mockSubscriptionIndex,
                List.of(Subscription.builder().id("sub-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockSubRequestTable, mockSubRequestIndex,
                List.of(SubscriptionRequest.builder().id("sr-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockSubTargetTable, mockSubTargetIndex,
                List.of(SubscriptionTarget.builder().id("st-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockDataSourceRunTable, mockDataSourceRunIndex,
                List.of(DataSourceRun.builder().id("run-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockDataSourceTable, mockDataSourceIndex,
                List.of(DataSource.builder().id("ds-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockDataProductTable, mockDataProductIndex,
                List.of(DataProduct.builder().id("dp-1").revisionKey("LATEST").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockAssetFilterTable, mockAssetFilterIndex,
                List.of(AssetFilter.builder().id("af-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockAssetTable, mockAssetIndex, List.of(
                Asset.builder().id("asset-1").revisionKey("LATEST").domainId(VALID_DOMAIN_ID).build(),
                Asset.builder().id("asset-1").revisionKey("REV#1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockGlossaryTermTable, mockGlossaryTermIndex,
                List.of(GlossaryTerm.builder().id("gt-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockGlossaryTable, mockGlossaryIndex,
                List.of(Glossary.builder().id("gl-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockAssetTypeTable, mockAssetTypeIndex,
                List.of(AssetType.builder().typeKey(VALID_DOMAIN_ID + "#CustomAsset").revisionKey("LATEST").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockFormTypeTable, mockFormTypeIndex,
                List.of(FormType.builder().typeKey(VALID_DOMAIN_ID + "#CustomForm").revisionKey("LATEST").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockEnvironmentTable, mockEnvironmentIndex,
                List.of(Environment.builder().id("env-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockEnvProfileTable, mockEnvProfileIndex,
                List.of(EnvironmentProfile.builder().id("prof-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockProjectMembershipTable, mockProjectMembershipIndex,
                List.of(ProjectMembership.builder().projectId("proj-1").memberKey("USER#u1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockProjectTable, mockProjectIndex,
                List.of(Project.builder().id("proj-1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockDomainUnitTable, mockDomainUnitIndex,
                List.of(DomainUnit.builder().id(ROOT_UNIT_ID).domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockUserProfileTable, mockUserProfileIndex,
                List.of(UserProfile.builder().id("u1").domainId(VALID_DOMAIN_ID).build()));
        stubIndexQuery(mockNotificationTable, mockNotificationIndex,
                List.of(Notification.builder().id("notif-1").domainIdentifier(VALID_DOMAIN_ID).build()));

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("cascadeDelete", "true")));

        assertEquals(202, response.getStatusCode());
        verify(mockSubGrantTable, times(1)).deleteItem(any(Key.class));
        verify(mockSubscriptionTable, times(1)).deleteItem(any(Key.class));
        verify(mockSubRequestTable, times(1)).deleteItem(any(Key.class));
        verify(mockSubTargetTable, times(1)).deleteItem(any(Key.class));
        verify(mockDataSourceRunTable, times(1)).deleteItem(any(Key.class));
        verify(mockDataSourceTable, times(1)).deleteItem(any(Key.class));
        verify(mockDataProductTable, times(1)).deleteItem(any(Key.class));
        verify(mockAssetFilterTable, times(1)).deleteItem(any(Key.class));
        verify(mockAssetTable, times(2)).deleteItem(any(Key.class));
        verify(mockGlossaryTermTable, times(1)).deleteItem(any(Key.class));
        verify(mockGlossaryTable, times(1)).deleteItem(any(Key.class));
        verify(mockAssetTypeTable, times(1)).deleteItem(any(Key.class));
        verify(mockFormTypeTable, times(1)).deleteItem(any(Key.class));
        verify(mockEnvironmentTable, times(1)).deleteItem(any(Key.class));
        verify(mockEnvProfileTable, times(1)).deleteItem(any(Key.class));
        verify(mockProjectMembershipTable, times(1)).deleteItem(any(Key.class));
        verify(mockProjectTable, times(1)).deleteItem(any(Key.class));
        verify(mockDomainUnitTable, times(1)).deleteItem(any(Key.class));
        verify(mockUserProfileTable, times(1)).deleteItem(any(Key.class));
        verify(mockNotificationTable, times(1)).deleteItem(any(Key.class));
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testSkipDeletionCheckBypassesChildQueries() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);

        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true")));

        assertEquals(202, response.getStatusCode());
        verify(mockSubGrantTable, never()).index(anyString());
        verify(mockSubscriptionTable, never()).index(anyString());
        verify(mockSubRequestTable, never()).index(anyString());
        verify(mockSubTargetTable, never()).index(anyString());
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testBothSkipAndCascadeReturns400() {
        APIGatewayProxyResponseEvent response = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true", "cascadeDelete", "true")));

        assertEquals(400, response.getStatusCode());
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }
}
