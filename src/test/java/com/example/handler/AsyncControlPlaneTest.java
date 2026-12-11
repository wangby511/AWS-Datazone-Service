package com.example.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.example.constant.Constants;
import com.example.handler.api.datasource.StartDataSourceRun;
import com.example.handler.api.environment.CreateEnvironment;
import com.example.handler.api.notification.ListNotifications;
import com.example.handler.api.subscription.AcceptSubscriptionRequest;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.AssetListingDetails;
import com.example.model.AsyncTaskMessage;
import com.example.model.DataProduct;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Notification;
import com.example.model.Notification.NotificationResource;
import com.example.model.Notification.Topic;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.AsyncTaskType;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnableSetting;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.ListingStatus;
import com.example.model.StatusEnums.NotificationResourceType;
import com.example.model.StatusEnums.NotificationRole;
import com.example.model.StatusEnums.NotificationType;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.StatusEnums.TaskStatus;
import com.example.model.SubscribedListing;
import com.example.model.SubscribedPrincipal;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.AsyncTaskPublisher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AsyncControlPlaneTest {

    @Mock private DynamoDbTable<Domain> domainTable;
    @Mock private DynamoDbTable<Project> projectTable;
    @Mock private DynamoDbTable<EnvironmentProfile> envProfileTable;
    @Mock private DynamoDbTable<Environment> environmentTable;
    @Mock private DynamoDbIndex<Environment> envByProjectIndex;
    @Mock private DynamoDbTable<DataSource> dataSourceTable;
    @Mock private DynamoDbTable<DataSourceRun> dataSourceRunTable;
    @Mock private DynamoDbTable<Asset> assetTable;
    @Mock private DynamoDbIndex<Asset> assetByExternalIdIndex;
    @Mock private DynamoDbIndex<Asset> assetByListingIdIndex;
    @Mock private DynamoDbTable<SubscriptionRequest> subscriptionRequestTable;
    @Mock private DynamoDbTable<Subscription> subscriptionTable;
    @Mock private DynamoDbIndex<Subscription> subscriptionByListingIndex;
    @Mock private DynamoDbTable<SubscriptionTarget> subscriptionTargetTable;
    @Mock private DynamoDbIndex<SubscriptionTarget> targetByProjectIndex;
    @Mock private DynamoDbTable<SubscriptionGrant> subscriptionGrantTable;
    @Mock private DynamoDbTable<ProjectMembership> membershipTable;
    @Mock private DynamoDbTable<UserProfile> userProfileTable;
    @Mock private DynamoDbTable<DataProduct> dataProductTable;
    @Mock private DynamoDbTable<AssetFilter> assetFilterTable;
    @Mock private DynamoDbTable<Notification> notificationTable;
    @Mock private DynamoDbIndex<Notification> notificationByDomainIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private List<AsyncTaskMessage> publishedMessages;
    private AsyncTaskPublisher capturingPublisher;
    private AsyncControlPlaneWorker worker;

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-12345678901234567890";
    private static final String CONSUMER_PROJECT_ID = "proj-consumer-1234567890";
    private static final String PROFILE_ID = "prof-12345678901234567890";
    private static final String ENV_ID = "env-12345678901234567890";
    private static final String DS_ID = "ds-12345678901234567890";
    private static final String ASSET_ID = "asset-12345678901234567890";
    private static final String LISTING_ID = "lst-12345678901234567890";
    private static final String REQ_ID = "sr-12345678901234567890";
    private static final String TARGET_ID = "st-12345678901234567890";

    @BeforeEach
    void setUp() {
        publishedMessages = new ArrayList<>();
        capturingPublisher = new AsyncTaskPublisher() {
            @Override
            public boolean isAsyncEnabled() {
                return true;
            }

            @Override
            public void publish(AsyncTaskMessage message) {
                publishedMessages.add(message);
            }
        };
        worker = new AsyncControlPlaneWorker(
                environmentTable, projectTable, dataSourceTable, dataSourceRunTable,
                assetTable, subscriptionTable, subscriptionGrantTable, notificationTable, mapper);
    }

    @SuppressWarnings("unchecked")
    private <T> void stubIndex(DynamoDbTable<T> table, String indexName, DynamoDbIndex<T> index, List<T> items) {
        when(table.index(indexName)).thenReturn(index);
        SdkIterable<Page<T>> pages = mock(SdkIterable.class);
        when(index.query(any(QueryEnhancedRequest.class))).thenReturn(pages);
        when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(items)).iterator());
    }

    private SQSEvent toSqsEvent(String messageId, AsyncTaskMessage task) throws Exception {
        SQSEvent.SQSMessage msg = new SQSEvent.SQSMessage();
        msg.setMessageId(messageId);
        msg.setBody(mapper.writeValueAsString(task));
        SQSEvent event = new SQSEvent();
        event.setRecords(List.of(msg));
        return event;
    }

    // ------------------------------------------------------------------
    // 1. CreateEnvironment (CREATING -> SQS -> ACTIVE + Notification)
    // ------------------------------------------------------------------

    @Test
    void testCreateEnvironmentAsyncLifecycleAndIdempotentReplay() throws Exception {
        when(domainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build()))
                .thenReturn(Domain.builder().id(DOMAIN_ID).name("Analytics").status(DomainStatus.AVAILABLE).build());
        Project activeProject = Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID)
                .name("DataScience").projectStatus(ProjectStatus.ACTIVE).build();
        when(projectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build())).thenReturn(activeProject);
        when(envProfileTable.getItem(Key.builder().partitionValue(PROFILE_ID).build()))
                .thenReturn(EnvironmentProfile.builder().id(PROFILE_ID).domainId(DOMAIN_ID)
                        .projectId(PROJECT_ID).awsAccountId("123456789012").awsAccountRegion("us-east-1").build());
        stubIndex(environmentTable, Constants.GSI_BY_PROJECT, envByProjectIndex, Collections.emptyList());

        CreateEnvironment handler = new CreateEnvironment(
                environmentTable, domainTable, projectTable, envProfileTable,
                null, null, capturingPublisher, mapper);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"name\":\"dev-env\",\"projectIdentifier\":\"" + PROJECT_ID
                        + "\",\"environmentProfileIdentifier\":\"" + PROFILE_ID + "\"}"));

        assertEquals(201, resp.getStatusCode());
        JsonNode body = mapper.readTree(resp.getBody());
        assertEquals("CREATING", body.get("status").asText());
        String createdEnvId = body.get("id").asText();

        assertEquals(1, publishedMessages.size());
        AsyncTaskMessage msg = publishedMessages.get(0);
        assertEquals(AsyncTaskType.PROVISION_ENVIRONMENT, msg.getTaskType());
        assertEquals(DOMAIN_ID, msg.getDomainId());
        assertEquals(createdEnvId, msg.getResourceId());

        // Capture persisted CREATING environment and feed it to AsyncControlPlaneWorker
        ArgumentCaptor<Environment> envCaptor = ArgumentCaptor.forClass(Environment.class);
        verify(environmentTable, times(1)).putItem(envCaptor.capture());
        Environment creatingEnv = envCaptor.getValue();
        assertEquals(EnvironmentStatus.CREATING, creatingEnv.getStatus());

        when(environmentTable.getItem(Key.builder().partitionValue(createdEnvId).build())).thenReturn(creatingEnv);

        SQSBatchResponse batchResp = worker.handleRequest(toSqsEvent("msg-env-1", msg), null);
        assertTrue(batchResp.getBatchItemFailures().isEmpty());
        assertEquals(EnvironmentStatus.ACTIVE, creatingEnv.getStatus());

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationTable, times(1)).putItem(notifCaptor.capture());
        Notification notif = notifCaptor.getValue();
        assertEquals(DOMAIN_ID, notif.getDomainIdentifier());
        assertEquals(NotificationType.EVENT, notif.getType());
        assertEquals("ENVIRONMENT_PROVISIONING", notif.getTopic().getSubject());
        assertEquals(NotificationRole.PROJECT_OWNER, notif.getTopic().getRole());
        assertEquals("ACTIVE", notif.getMetadata().get("status"));

        // Replaying the same SQS message when Environment is already ACTIVE is a no-op (idempotent)
        SQSBatchResponse replayResp = worker.handleRequest(toSqsEvent("msg-env-dup", msg), null);
        assertTrue(replayResp.getBatchItemFailures().isEmpty());
        verify(environmentTable, times(2)).putItem(any(Environment.class)); // 1 create + 1 activate, NOT 3
        verify(notificationTable, times(1)).putItem(any(Notification.class));
    }

    @Test
    void testProvisionEnvironmentTransitionsToCreateFailedWhenProjectInactive() throws Exception {
        Environment env = Environment.builder()
                .id(ENV_ID).domainId(DOMAIN_ID).projectId(PROJECT_ID)
                .name("orphan-env").status(EnvironmentStatus.CREATING).build();
        when(environmentTable.getItem(Key.builder().partitionValue(ENV_ID).build())).thenReturn(env);
        when(projectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID)
                        .name("ClosingProj").projectStatus(ProjectStatus.DELETING).build());

        AsyncTaskMessage msg = AsyncTaskMessage.builder()
                .taskType(AsyncTaskType.PROVISION_ENVIRONMENT)
                .domainId(DOMAIN_ID).resourceId(ENV_ID).projectId(PROJECT_ID).build();

        SQSBatchResponse resp = worker.handleRequest(toSqsEvent("msg-env-fail", msg), null);
        assertTrue(resp.getBatchItemFailures().isEmpty());
        assertEquals(EnvironmentStatus.CREATE_FAILED, env.getStatus());

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationTable).putItem(notifCaptor.capture());
        assertEquals("CREATE_FAILED", notifCaptor.getValue().getMetadata().get("status"));
    }

    // ------------------------------------------------------------------
    // 2. StartDataSourceRun (REQUESTED -> SQS -> RUNNING -> SUCCESS + Assets + Notification)
    // ------------------------------------------------------------------

    @Test
    void testStartDataSourceRunAsyncLifecycle() throws Exception {
        when(domainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build()))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        DataSource ds = DataSource.builder()
                .id(DS_ID).domainId(DOMAIN_ID).projectId(PROJECT_ID).environmentId(ENV_ID)
                .name("glue-orders").type("GLUE").status(DataSourceStatus.READY)
                .enableSetting(EnableSetting.ENABLED).publishOnImport(true).build();
        when(dataSourceTable.getItem(Key.builder().partitionValue(DS_ID).build())).thenReturn(ds);
        when(projectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).name("OrdersProj").projectStatus(ProjectStatus.ACTIVE).build());
        stubIndex(assetTable, Constants.GSI_BY_EXTERNAL_ID, assetByExternalIdIndex, Collections.emptyList());

        StartDataSourceRun handler = new StartDataSourceRun(
                dataSourceTable, dataSourceRunTable, assetTable, domainTable,
                null, null, capturingPublisher, mapper);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", DS_ID))
                .withBody("{\"simulatedAssets\":[{\"name\":\"orders_tbl\",\"externalIdentifier\":\"glue://orders_tbl\"}]}"));

        assertEquals(200, resp.getStatusCode());
        JsonNode body = mapper.readTree(resp.getBody());
        assertEquals("REQUESTED", body.get("status").asText());
        assertEquals(DataSourceStatus.RUNNING, ds.getStatus());
        String runId = body.get("id").asText();

        assertEquals(1, publishedMessages.size());
        AsyncTaskMessage msg = publishedMessages.get(0);
        assertEquals(AsyncTaskType.EXECUTE_DATA_SOURCE_RUN, msg.getTaskType());
        assertEquals(runId, msg.getResourceId());
        assertEquals(DS_ID, msg.getSecondaryResourceId());
        assertEquals(1, msg.getSimulatedAssets().size());

        ArgumentCaptor<DataSourceRun> runCaptor = ArgumentCaptor.forClass(DataSourceRun.class);
        verify(dataSourceRunTable, times(1)).putItem(runCaptor.capture());
        DataSourceRun requestedRun = runCaptor.getValue();
        when(dataSourceRunTable.getItem(Key.builder().partitionValue(runId).build())).thenReturn(requestedRun);

        SQSBatchResponse batchResp = worker.handleRequest(toSqsEvent("msg-run-1", msg), null);
        assertTrue(batchResp.getBatchItemFailures().isEmpty());
        assertEquals(DataSourceRunStatus.SUCCESS, requestedRun.getStatus());
        assertEquals(1, requestedRun.getRunStatisticsForAssets().getAdded());
        assertEquals(DataSourceStatus.READY, ds.getStatus());
        assertEquals(DataSourceRunStatus.SUCCESS, ds.getLastRunStatus());
        assertNotNull(requestedRun.getStartedAt());
        assertNotNull(requestedRun.getStoppedAt());

        // Asset LATEST + REV#1 written
        verify(assetTable, times(2)).putItem(any(Asset.class));

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationTable, times(1)).putItem(notifCaptor.capture());
        assertEquals("DATA_SOURCE_RUN", notifCaptor.getValue().getTopic().getSubject());
        assertEquals("SUCCESS", notifCaptor.getValue().getMetadata().get("status"));
    }

    // ------------------------------------------------------------------
    // 3. AcceptSubscriptionRequest -> Async Grant (PENDING -> retry on CREATING env -> COMPLETED)
    // ------------------------------------------------------------------

    @Test
    void testAcceptSubscriptionRequestAsyncGrantRetriesWhileEnvCreatingThenCompletes() throws Exception {
        when(domainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build()))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        SubscriptionRequest subReq = SubscriptionRequest.builder()
                .id(REQ_ID).domainId(DOMAIN_ID).status(SubscriptionRequestStatus.PENDING)
                .approverProjectId(PROJECT_ID).requesterProjectId(CONSUMER_PROJECT_ID)
                .subscribedPrincipals(List.of(SubscribedPrincipal.builder()
                        .project(SubscribedPrincipal.SubscribedProject.builder()
                                .id(CONSUMER_PROJECT_ID).name("ConsumerProj").build())
                        .build()))
                .subscribedListings(List.of(SubscribedListing.builder()
                        .id(LISTING_ID).revision("1").name("Orders").ownerProjectId(PROJECT_ID)
                        .item(SubscribedListing.SubscribedListingItem.builder()
                                .assetListing(SubscribedListing.SubscribedAssetListing.builder()
                                        .entityId(ASSET_ID).entityRevision("1")
                                        .entityType("amazon.datazone.GlueTableAssetType").build())
                                .build())
                        .build()))
                .build();
        when(subscriptionRequestTable.getItem(Key.builder().partitionValue(REQ_ID).build())).thenReturn(subReq);

        Asset publishedAsset = Asset.builder()
                .id(ASSET_ID).revision("1").revisionKey(Constants.ASSET_REVISION_LATEST).domainId(DOMAIN_ID)
                .name("Orders").typeIdentifier("amazon.datazone.GlueTableAssetType")
                .listing(AssetListingDetails.builder().listingId(LISTING_ID).listingStatus(ListingStatus.ACTIVE).build())
                .build();
        stubIndex(assetTable, Constants.GSI_BY_LISTING_ID, assetByListingIdIndex, List.of(publishedAsset));

        Project consumerProj = Project.builder().id(CONSUMER_PROJECT_ID).domainId(DOMAIN_ID)
                .name("ConsumerProj").projectStatus(ProjectStatus.ACTIVE).build();
        when(projectTable.getItem(Key.builder().partitionValue(CONSUMER_PROJECT_ID).build())).thenReturn(consumerProj);

        SubscriptionTarget target = SubscriptionTarget.builder()
                .id(TARGET_ID).domainId(DOMAIN_ID).projectId(CONSUMER_PROJECT_ID).environmentId(ENV_ID)
                .subscriptionGrantCreationMode(SubscriptionGrantCreationMode.AUTOMATIC)
                .applicableAssetTypes(List.of("amazon.datazone.GlueTableAssetType")).build();
        stubIndex(subscriptionTable, Constants.GSI_BY_LISTING, subscriptionByListingIndex, Collections.emptyList());
        stubIndex(subscriptionTargetTable, Constants.GSI_BY_PROJECT, targetByProjectIndex, List.of(target));

        AcceptSubscriptionRequest handler = new AcceptSubscriptionRequest(
                subscriptionRequestTable, subscriptionTable, subscriptionTargetTable,
                subscriptionGrantTable, assetTable, domainTable, projectTable,
                null, null, dataProductTable, assetFilterTable, capturingPublisher, mapper);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", REQ_ID))
                .withBody("{\"decisionComment\":\"approved\"}"));

        assertEquals(200, resp.getStatusCode());
        assertEquals(1, publishedMessages.size());
        AsyncTaskMessage grantMsg = publishedMessages.get(0);
        assertEquals(AsyncTaskType.PROVISION_SUBSCRIPTION_GRANT, grantMsg.getTaskType());

        ArgumentCaptor<Subscription> subCaptor = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptionTable).putItem(subCaptor.capture());
        Subscription createdSub = subCaptor.getValue();

        ArgumentCaptor<SubscriptionGrant> grantCaptor = ArgumentCaptor.forClass(SubscriptionGrant.class);
        verify(subscriptionGrantTable).putItem(grantCaptor.capture());
        SubscriptionGrant pendingGrant = grantCaptor.getValue();
        assertEquals(SubscriptionGrantOverallStatus.PENDING, pendingGrant.getStatus());
        assertEquals(SubscriptionGrantStatus.GRANT_PENDING, pendingGrant.getAssets().get(0).getStatus());
        assertNull(pendingGrant.getAssets().get(0).getGrantedTimestamp());

        when(subscriptionGrantTable.getItem(Key.builder().partitionValue(pendingGrant.getId()).build())).thenReturn(pendingGrant);
        when(subscriptionTable.getItem(Key.builder().partitionValue(createdSub.getId()).build())).thenReturn(createdSub);

        // Attempt 1: Target Environment is still CREATING -> worker reports batchItemFailure for SQS retry
        Environment targetEnv = Environment.builder().id(ENV_ID).domainId(DOMAIN_ID)
                .status(EnvironmentStatus.CREATING).build();
        when(environmentTable.getItem(Key.builder().partitionValue(ENV_ID).build())).thenReturn(targetEnv);

        SQSBatchResponse retryResp = worker.handleRequest(toSqsEvent("msg-grant-retry", grantMsg), null);
        assertEquals(1, retryResp.getBatchItemFailures().size());
        assertEquals("msg-grant-retry", retryResp.getBatchItemFailures().get(0).getItemIdentifier());
        assertEquals(SubscriptionGrantOverallStatus.PENDING, pendingGrant.getStatus());
        verify(notificationTable, never()).putItem(any(Notification.class));

        // Attempt 2: Target Environment is now ACTIVE -> worker completes grant & emits Notification
        targetEnv.setStatus(EnvironmentStatus.ACTIVE);
        SQSBatchResponse successResp = worker.handleRequest(toSqsEvent("msg-grant-ok", grantMsg), null);
        assertTrue(successResp.getBatchItemFailures().isEmpty());
        assertEquals(SubscriptionGrantOverallStatus.COMPLETED, pendingGrant.getStatus());
        assertEquals(SubscriptionGrantStatus.GRANTED, pendingGrant.getAssets().get(0).getStatus());
        assertNotNull(pendingGrant.getAssets().get(0).getGrantedTimestamp());

        ArgumentCaptor<Notification> notifCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationTable, times(1)).putItem(notifCaptor.capture());
        assertEquals("SUBSCRIPTION_GRANT", notifCaptor.getValue().getTopic().getSubject());
        assertEquals(NotificationRole.PROJECT_SUBSCRIBER, notifCaptor.getValue().getTopic().getRole());
        assertEquals("COMPLETED", notifCaptor.getValue().getMetadata().get("status"));
    }

    @Test
    void testProvisionSubscriptionGrantFailsWhenSubscriptionRevoked() throws Exception {
        SubscriptionGrant grant = SubscriptionGrant.builder()
                .id("sg-revoked").domainId(DOMAIN_ID).subscriptionId("sub-revoked").environmentId(ENV_ID)
                .status(SubscriptionGrantOverallStatus.PENDING)
                .assets(List.of(SubscribedAsset.builder()
                        .assetId(ASSET_ID).status(SubscriptionGrantStatus.GRANT_PENDING).build()))
                .build();
        when(subscriptionGrantTable.getItem(Key.builder().partitionValue("sg-revoked").build())).thenReturn(grant);
        when(environmentTable.getItem(Key.builder().partitionValue(ENV_ID).build()))
                .thenReturn(Environment.builder().id(ENV_ID).domainId(DOMAIN_ID).status(EnvironmentStatus.ACTIVE).build());
        when(subscriptionTable.getItem(Key.builder().partitionValue("sub-revoked").build()))
                .thenReturn(Subscription.builder().id("sub-revoked").domainId(DOMAIN_ID)
                        .owningProjectId(CONSUMER_PROJECT_ID).status(SubscriptionStatus.REVOKED).build());
        when(projectTable.getItem(Key.builder().partitionValue(CONSUMER_PROJECT_ID).build()))
                .thenReturn(Project.builder().id(CONSUMER_PROJECT_ID).name("ConsumerProj").build());

        AsyncTaskMessage msg = AsyncTaskMessage.builder()
                .taskType(AsyncTaskType.PROVISION_SUBSCRIPTION_GRANT)
                .domainId(DOMAIN_ID).resourceId("sg-revoked").secondaryResourceId("sub-revoked")
                .projectId(CONSUMER_PROJECT_ID).build();

        SQSBatchResponse resp = worker.handleRequest(toSqsEvent("msg-grant-revoked", msg), null);
        assertTrue(resp.getBatchItemFailures().isEmpty());
        assertEquals(SubscriptionGrantOverallStatus.GRANT_FAILED, grant.getStatus());
        assertEquals(SubscriptionGrantStatus.GRANT_FAILED, grant.getAssets().get(0).getStatus());
        assertNotNull(grant.getAssets().get(0).getFailureCause());
        verify(notificationTable, times(1)).putItem(any(Notification.class));
    }

    // ------------------------------------------------------------------
    // 4. Partial Batch Failure Reporting (1 succeeds, 1 fails in same batch)
    // ------------------------------------------------------------------

    @Test
    void testPartialBatchFailureReportsOnlyFailedMessageId() throws Exception {
        Environment healthyEnv = Environment.builder()
                .id("env-healthy").domainId(DOMAIN_ID).projectId(PROJECT_ID)
                .name("healthy").status(EnvironmentStatus.CREATING).build();
        when(environmentTable.getItem(Key.builder().partitionValue("env-healthy").build())).thenReturn(healthyEnv);
        when(projectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).name("P1").projectStatus(ProjectStatus.ACTIVE).build());

        SQSEvent.SQSMessage okMsg = new SQSEvent.SQSMessage();
        okMsg.setMessageId("msg-ok");
        okMsg.setBody(mapper.writeValueAsString(AsyncTaskMessage.builder()
                .taskType(AsyncTaskType.PROVISION_ENVIRONMENT)
                .domainId(DOMAIN_ID).resourceId("env-healthy").projectId(PROJECT_ID).build()));

        SQSEvent.SQSMessage badMsg = new SQSEvent.SQSMessage();
        badMsg.setMessageId("msg-malformed");
        badMsg.setBody("{\"invalid\":true}");

        SQSEvent batch = new SQSEvent();
        batch.setRecords(List.of(okMsg, badMsg));

        SQSBatchResponse resp = worker.handleRequest(batch, null);
        assertEquals(EnvironmentStatus.ACTIVE, healthyEnv.getStatus());
        assertEquals(1, resp.getBatchItemFailures().size());
        assertEquals("msg-malformed", resp.getBatchItemFailures().get(0).getItemIdentifier());
    }

    // ------------------------------------------------------------------
    // 5. ListNotifications API (filtering, descending order, pagination)
    // ------------------------------------------------------------------

    @Test
    void testListNotificationsFilteringSortingAndPagination() throws Exception {
        when(domainTable.getItem(Key.builder().partitionValue(DOMAIN_ID).build()))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());

        Notification n1 = Notification.builder()
                .id("notif-1").domainIdentifier(DOMAIN_ID).type(NotificationType.EVENT)
                .title("Env Active")
                .topic(Topic.builder().subject("ENVIRONMENT_PROVISIONING")
                        .resource(NotificationResource.builder().type(NotificationResourceType.PROJECT).id(PROJECT_ID).build())
                        .role(NotificationRole.PROJECT_OWNER).build())
                .creationTimestamp("2026-12-01T10:00:00Z").build();
        Notification n2 = Notification.builder()
                .id("notif-2").domainIdentifier(DOMAIN_ID).type(NotificationType.EVENT)
                .title("Run Completed")
                .topic(Topic.builder().subject("DATA_SOURCE_RUN")
                        .resource(NotificationResource.builder().type(NotificationResourceType.PROJECT).id(PROJECT_ID).build())
                        .role(NotificationRole.PROJECT_CONTRIBUTOR).build())
                .creationTimestamp("2026-12-01T12:00:00Z").build();
        Notification n3 = Notification.builder()
                .id("notif-3").domainIdentifier(DOMAIN_ID).type(NotificationType.TASK)
                .taskStatus(TaskStatus.ACTIVE).title("Approve Request")
                .topic(Topic.builder().subject("SUBSCRIPTION_REQUEST").role(NotificationRole.PROJECT_OWNER).build())
                .creationTimestamp("2026-12-01T11:00:00Z").build();

        stubIndex(notificationTable, Constants.GSI_BY_DOMAIN, notificationByDomainIndex, List.of(n1, n2, n3));

        ListNotifications handler = new ListNotifications(notificationTable, domainTable, mapper);

        // 1. All notifications sorted descending by creationTimestamp (n2, n3, n1) with maxResults=2
        APIGatewayProxyResponseEvent page1 = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("maxResults", "2")));
        assertEquals(200, page1.getStatusCode());
        JsonNode p1 = mapper.readTree(page1.getBody());
        assertEquals(2, p1.get("notifications").size());
        assertEquals("notif-2", p1.get("notifications").get(0).get("id").asText());
        assertEquals("notif-3", p1.get("notifications").get(1).get("id").asText());
        assertEquals("2", p1.get("nextToken").asText());

        // 2. Filter by type=EVENT and subjects=DATA_SOURCE_RUN
        stubIndex(notificationTable, Constants.GSI_BY_DOMAIN, notificationByDomainIndex, List.of(n1, n2, n3));
        APIGatewayProxyResponseEvent filtered = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("type", "EVENT", "subjects", "DATA_SOURCE_RUN")));
        assertEquals(200, filtered.getStatusCode());
        JsonNode fNode = mapper.readTree(filtered.getBody());
        assertEquals(1, fNode.get("notifications").size());
        assertEquals("notif-2", fNode.get("notifications").get(0).get("id").asText());
        assertNull(fNode.get("nextToken"));

        // 3. Invalid type returns 400
        APIGatewayProxyResponseEvent badType = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("type", "BOGUS")));
        assertEquals(400, badType.getStatusCode());
    }
}
