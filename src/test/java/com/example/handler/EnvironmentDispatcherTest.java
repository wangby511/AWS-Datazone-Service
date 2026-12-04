package com.example.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.Asset;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.utils.PaginationUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnvironmentDispatcherTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<EnvironmentProfile> mockEnvProfileTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvironmentTable;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbTable<DataSource> mockDataSourceTable;
    @Mock
    private DynamoDbTable<DataSourceRun> mockDataSourceRunTable;
    @Mock
    private DynamoDbTable<SubscriptionTarget> mockSubTargetTable;
    @Mock
    private DynamoDbTable<SubscriptionRequest> mockSubRequestTable;
    @Mock
    private DynamoDbTable<Subscription> mockSubscriptionTable;
    @Mock
    private DynamoDbTable<SubscriptionGrant> mockSubGrantTable;

    @Test
    void testDynamoDbBeanTableSchemasForAll11Tables() {
        TableSchema<Domain> domainSchema = TableSchema.fromBean(Domain.class);
        assertEquals("id", domainSchema.tableMetadata().primaryPartitionKey());

        TableSchema<Project> projectSchema = TableSchema.fromBean(Project.class);
        assertEquals("id", projectSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", projectSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));

        TableSchema<EnvironmentProfile> profileSchema = TableSchema.fromBean(EnvironmentProfile.class);
        assertEquals("id", profileSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", profileSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("projectId", profileSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));

        TableSchema<Environment> envSchema = TableSchema.fromBean(Environment.class);
        assertEquals("id", envSchema.tableMetadata().primaryPartitionKey());
        assertEquals("environmentProfileId", envSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROFILE));

        TableSchema<Asset> assetSchema = TableSchema.fromBean(Asset.class);
        assertEquals("id", assetSchema.tableMetadata().primaryPartitionKey());
        assertEquals("revisionKey", assetSchema.tableMetadata().primarySortKey().orElse(null));
        assertEquals("listingId", assetSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_LISTING_ID));
        assertEquals("revisionKey", assetSchema.tableMetadata().indexSortKey(Constants.GSI_BY_LISTING_ID).orElse(null));

        TableSchema<DataSource> dsSchema = TableSchema.fromBean(DataSource.class);
        assertEquals("id", dsSchema.tableMetadata().primaryPartitionKey());
        assertEquals("environmentId", dsSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_ENVIRONMENT));

        TableSchema<DataSourceRun> runSchema = TableSchema.fromBean(DataSourceRun.class);
        assertEquals("id", runSchema.tableMetadata().primaryPartitionKey());
        assertEquals("dataSourceId", runSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DATA_SOURCE));

        TableSchema<SubscriptionTarget> targetSchema = TableSchema.fromBean(SubscriptionTarget.class);
        assertEquals("id", targetSchema.tableMetadata().primaryPartitionKey());
        assertEquals("environmentId", targetSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_ENVIRONMENT));
        assertEquals("projectId", targetSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));

        TableSchema<SubscriptionRequest> reqSchema = TableSchema.fromBean(SubscriptionRequest.class);
        assertEquals("id", reqSchema.tableMetadata().primaryPartitionKey());
        assertEquals("approverProjectId", reqSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_APPROVER_PROJECT));
        assertEquals("requesterProjectId", reqSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_REQUESTER_PROJECT));

        TableSchema<Subscription> subSchema = TableSchema.fromBean(Subscription.class);
        assertEquals("id", subSchema.tableMetadata().primaryPartitionKey());
        assertEquals("subscribedListingId", subSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_LISTING));
        assertEquals("owningProjectId", subSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_OWNING_PROJECT));
        assertEquals("approverProjectId", subSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_APPROVER_PROJECT));

        TableSchema<SubscriptionGrant> grantSchema = TableSchema.fromBean(SubscriptionGrant.class);
        assertEquals("id", grantSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", grantSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("subscriptionId", grantSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_SUBSCRIPTION));
        assertEquals("subscriptionTargetId", grantSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_TARGET));
        assertEquals("environmentId", grantSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_ENVIRONMENT));
    }

    @Test
    void testPaginationTokenRoundTrip() {
        Map<String, AttributeValue> key = Map.of(
                "domainId", AttributeValue.builder().s("dzd-abc").build(),
                "id", AttributeValue.builder().s("proj-123").build()
        );
        String encoded = PaginationUtils.encodeToken(key);
        assertNotNull(encoded);

        Map<String, AttributeValue> decoded = PaginationUtils.decodeToken(encoded);
        assertNotNull(decoded);
        assertEquals("dzd-abc", decoded.get("domainId").s());
        assertEquals("proj-123", decoded.get("id").s());
    }

    @Test
    void testDispatcherRoutesCoreAndSubscriptionPaths() {
        String domainId = "dzd-123456789012345678901234567890123456";
        String envId = "env-123";
        String targetId = "st-123";
        String reqId = "sr-123";
        String grantId = "sg-123";

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(domainId).name("Sales").status(DomainStatus.AVAILABLE).build());
        when(mockSubTargetTable.getItem(any(Key.class)))
                .thenReturn(SubscriptionTarget.builder().id(targetId).domainId(domainId).environmentId(envId).build());
        when(mockSubRequestTable.getItem(any(Key.class)))
                .thenReturn(SubscriptionRequest.builder().id(reqId).domainId(domainId).build());
        when(mockSubGrantTable.getItem(any(Key.class)))
                .thenReturn(SubscriptionGrant.builder().id(grantId).domainId(domainId).build());

        EnvironmentDispatcher dispatcher = new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                EnvironmentDispatcher.createDefaultObjectMapper());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId)), null).getStatusCode());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId, "identifier", envId, "targetIdentifier", targetId)), null).getStatusCode());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId, "identifier", reqId)), null).getStatusCode());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId, "identifier", grantId)), null).getStatusCode());
    }

    @Test
    void testUnknownRouteAndMethodReturnJsonErrors() {
        EnvironmentDispatcher dispatcher = new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                EnvironmentDispatcher.createDefaultObjectMapper());

        APIGatewayProxyResponseEvent notFound = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent().withResource("/v2/unknown").withHttpMethod("GET"), null);
        assertEquals(404, notFound.getStatusCode());
        assertEquals("application/json", notFound.getHeaders().get("Content-Type"));

        APIGatewayProxyResponseEvent methodNotAllowed = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent().withResource("/v2/domains").withHttpMethod("DELETE"), null);
        assertEquals(405, methodNotAllowed.getStatusCode());
        assertEquals("application/json", methodNotAllowed.getHeaders().get("Content-Type"));
    }
}
