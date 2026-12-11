package com.example.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.example.constant.Constants;
import com.example.handler.api.datasource.StartDataSourceRun;
import com.example.model.Asset;
import com.example.model.AsyncTaskMessage;
import com.example.model.DataSource;
import com.example.model.DataSourceErrorMessage;
import com.example.model.DataSourceRun;
import com.example.model.Environment;
import com.example.model.Notification;
import com.example.model.Notification.NotificationResource;
import com.example.model.Notification.Topic;
import com.example.model.Project;
import com.example.model.RunStatisticsForAssets;
import com.example.model.StatusEnums.AsyncTaskType;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.NotificationResourceType;
import com.example.model.StatusEnums.NotificationRole;
import com.example.model.StatusEnums.NotificationType;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionGrant.FailureCause;
import com.example.model.SubscriptionGrant.SubscribedAsset;
import com.example.utils.IdUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Background SQS Worker Lambda driving asynchronous control-plane state machines with partial batch failure reporting:
 * <ul>
 *   <li>{@link AsyncTaskType#PROVISION_ENVIRONMENT}: {@code CREATING -> ACTIVE | CREATE_FAILED}</li>
 *   <li>{@link AsyncTaskType#EXECUTE_DATA_SOURCE_RUN}: {@code REQUESTED -> RUNNING -> SUCCESS | PARTIALLY_SUCCEEDED | FAILED}
 *       (restoring {@code DataSource.status = READY})</li>
 *   <li>{@link AsyncTaskType#PROVISION_SUBSCRIPTION_GRANT}: {@code PENDING/GRANT_PENDING -> IN_PROGRESS/GRANT_IN_PROGRESS -> COMPLETED/GRANTED | GRANT_FAILED}
 *       (retries via SQS batch failure if target {@code Environment} is still {@code CREATING})</li>
 * </ul>
 * Every terminal state transition emits a domain {@link Notification} retrievable via {@code ListNotifications}.
 */
public class AsyncControlPlaneWorker implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<SubscriptionGrant> subscriptionGrantTable;
    private final DynamoDbTable<Notification> notificationTable;
    private final ObjectMapper mapper;

    public AsyncControlPlaneWorker() {
        DynamoDbClient ddb = DynamoDbClient.builder().build();
        DynamoDbEnhancedClient enhancedClient = DynamoDbEnhancedClient.builder().dynamoDbClient(ddb).build();
        this.mapper = EnvironmentDispatcher.createDefaultObjectMapper();

        this.environmentTable = enhancedClient.table(
                System.getenv("ENV_TABLE_NAME"), TableSchema.fromBean(Environment.class));
        this.projectTable = enhancedClient.table(
                System.getenv("PROJ_TABLE_NAME"), TableSchema.fromBean(Project.class));
        this.dataSourceTable = enhancedClient.table(
                System.getenv("DATA_SOURCE_TABLE_NAME"), TableSchema.fromBean(DataSource.class));
        this.dataSourceRunTable = enhancedClient.table(
                System.getenv("DATA_SOURCE_RUN_TABLE_NAME"), TableSchema.fromBean(DataSourceRun.class));
        this.assetTable = enhancedClient.table(
                System.getenv("ASSET_TABLE_NAME"), TableSchema.fromBean(Asset.class));
        this.subscriptionTable = enhancedClient.table(
                System.getenv("SUBSCRIPTION_TABLE_NAME"), TableSchema.fromBean(Subscription.class));
        this.subscriptionGrantTable = enhancedClient.table(
                System.getenv("SUBSCRIPTION_GRANT_TABLE_NAME"), TableSchema.fromBean(SubscriptionGrant.class));
        this.notificationTable = enhancedClient.table(
                System.getenv(Constants.NOTIFICATION_TABLE_ENV), TableSchema.fromBean(Notification.class));
    }

    public AsyncControlPlaneWorker(
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<Notification> notificationTable,
            ObjectMapper mapper) {
        this.environmentTable = environmentTable;
        this.projectTable = projectTable;
        this.dataSourceTable = dataSourceTable;
        this.dataSourceRunTable = dataSourceRunTable;
        this.assetTable = assetTable;
        this.subscriptionTable = subscriptionTable;
        this.subscriptionGrantTable = subscriptionGrantTable;
        this.notificationTable = notificationTable;
        this.mapper = mapper;
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        List<SQSBatchResponse.BatchItemFailure> failures = new ArrayList<>();
        if (event == null || event.getRecords() == null) {
            return SQSBatchResponse.builder().withBatchItemFailures(failures).build();
        }

        for (SQSEvent.SQSMessage sqsMsg : event.getRecords()) {
            long startNanos = System.nanoTime();
            AsyncTaskMessage task = null;
            try {
                task = mapper.readValue(sqsMsg.getBody(), AsyncTaskMessage.class);
                if (task == null || task.getTaskType() == null || task.getResourceId() == null) {
                    throw new IllegalArgumentException("Malformed AsyncTaskMessage: missing taskType or resourceId.");
                }
                processTask(task);
                logWorkerEvent(context, sqsMsg.getMessageId(), task, "SUCCEEDED", null, startNanos);
            } catch (Exception e) {
                logWorkerEvent(context, sqsMsg.getMessageId(), task, "RETRY_FAILED", e.getMessage(), startNanos);
                failures.add(SQSBatchResponse.BatchItemFailure.builder()
                        .withItemIdentifier(sqsMsg.getMessageId())
                        .build());
            }
        }
        return SQSBatchResponse.builder().withBatchItemFailures(failures).build();
    }

    void processTask(AsyncTaskMessage task) {
        switch (task.getTaskType()) {
            case PROVISION_ENVIRONMENT -> handleProvisionEnvironment(task);
            case EXECUTE_DATA_SOURCE_RUN -> handleExecuteDataSourceRun(task);
            case PROVISION_SUBSCRIPTION_GRANT -> handleProvisionSubscriptionGrant(task);
        }
    }

    private void handleProvisionEnvironment(AsyncTaskMessage task) {
        Environment env = environmentTable.getItem(Key.builder().partitionValue(task.getResourceId()).build());
        if (env == null || !task.getDomainId().equals(env.getDomainId())) {
            return;
        }
        // Idempotent guard: already transitioned out of CREATING
        if (env.getStatus() != EnvironmentStatus.CREATING) {
            return;
        }

        String now = Instant.now().toString();
        Project project = (projectTable != null && env.getProjectId() != null)
                ? projectTable.getItem(Key.builder().partitionValue(env.getProjectId()).build())
                : null;
        String projectName = (project != null) ? project.getName() : null;

        if (project == null || project.getProjectStatus() != ProjectStatus.ACTIVE) {
            env.setStatus(EnvironmentStatus.CREATE_FAILED);
            env.setUpdatedAt(now);
            environmentTable.putItem(env);
            emitNotification(
                    env.getDomainId(),
                    env.getProjectId(),
                    projectName,
                    NotificationRole.PROJECT_OWNER,
                    "ENVIRONMENT_PROVISIONING",
                    "Environment provisioning failed",
                    "Environment '" + env.getName() + "' (" + env.getId() + ") failed to provision because owning project is not ACTIVE.",
                    "/domains/" + env.getDomainId() + "/projects/" + env.getProjectId() + "/environments/" + env.getId(),
                    Map.of("environmentId", env.getId(), "status", EnvironmentStatus.CREATE_FAILED.name()),
                    now);
            return;
        }

        env.setStatus(EnvironmentStatus.ACTIVE);
        env.setUpdatedAt(now);
        environmentTable.putItem(env);

        emitNotification(
                env.getDomainId(),
                env.getProjectId(),
                projectName,
                NotificationRole.PROJECT_OWNER,
                "ENVIRONMENT_PROVISIONING",
                "Environment provisioning completed",
                "Environment '" + env.getName() + "' (" + env.getId() + ") is now ACTIVE.",
                "/domains/" + env.getDomainId() + "/projects/" + env.getProjectId() + "/environments/" + env.getId(),
                Map.of("environmentId", env.getId(), "status", EnvironmentStatus.ACTIVE.name()),
                now);
    }

    private void handleExecuteDataSourceRun(AsyncTaskMessage task) {
        DataSourceRun run = dataSourceRunTable.getItem(Key.builder().partitionValue(task.getResourceId()).build());
        if (run == null || !task.getDomainId().equals(run.getDomainId())) {
            return;
        }
        // Idempotent guard: already terminal
        if (run.getStatus() == DataSourceRunStatus.SUCCESS
                || run.getStatus() == DataSourceRunStatus.PARTIALLY_SUCCEEDED
                || run.getStatus() == DataSourceRunStatus.FAILED) {
            return;
        }

        String dataSourceId = (task.getSecondaryResourceId() != null) ? task.getSecondaryResourceId() : run.getDataSourceId();
        DataSource dataSource = dataSourceTable.getItem(Key.builder().partitionValue(dataSourceId).build());
        String startedAt = Instant.now().toString();

        if (dataSource == null || !task.getDomainId().equals(dataSource.getDomainId())) {
            String errDetail = "DataSource '" + dataSourceId + "' was deleted before run execution.";
            run.setStatus(DataSourceRunStatus.FAILED);
            run.setStartedAt(startedAt);
            run.setStoppedAt(startedAt);
            run.setUpdatedAt(startedAt);
            run.setErrorMessage(DataSourceErrorMessage.builder()
                    .errorType("RESOURCE_NOT_FOUND_EXCEPTION")
                    .errorDetail(errDetail)
                    .build());
            dataSourceRunTable.putItem(run);
            emitNotification(
                    run.getDomainId(), run.getProjectId(), null,
                    NotificationRole.PROJECT_CONTRIBUTOR,
                    "DATA_SOURCE_RUN",
                    "Data source run failed",
                    "Data source run '" + run.getId() + "' failed: " + errDetail,
                    "/domains/" + run.getDomainId() + "/projects/" + run.getProjectId() + "/data-sources/" + dataSourceId,
                    Map.of("dataSourceRunId", run.getId(), "dataSourceId", dataSourceId, "status", DataSourceRunStatus.FAILED.name()),
                    startedAt);
            return;
        }

        // State 1: REQUESTED -> RUNNING
        run.setStatus(DataSourceRunStatus.RUNNING);
        run.setStartedAt(startedAt);
        run.setUpdatedAt(startedAt);
        dataSourceRunTable.putItem(run);

        Project project = (projectTable != null && dataSource.getProjectId() != null)
                ? projectTable.getItem(Key.builder().partitionValue(dataSource.getProjectId()).build())
                : null;
        String projectName = (project != null) ? project.getName() : null;

        try {
            RunStatisticsForAssets stats = StartDataSourceRun.importSimulatedAssets(
                    task.getDomainId(), dataSource, task.getSimulatedAssets(), assetTable);
            String stoppedAt = Instant.now().toString();
            DataSourceRunStatus terminalStatus = (stats.getSkipped() > 0 && (stats.getAdded() + stats.getUpdated()) > 0)
                    ? DataSourceRunStatus.PARTIALLY_SUCCEEDED
                    : DataSourceRunStatus.SUCCESS;

            // State 2: RUNNING -> SUCCESS | PARTIALLY_SUCCEEDED
            run.setStatus(terminalStatus);
            run.setRunStatisticsForAssets(stats);
            run.setStoppedAt(stoppedAt);
            run.setUpdatedAt(stoppedAt);
            dataSourceRunTable.putItem(run);

            dataSource.setStatus(DataSourceStatus.READY);
            dataSource.setLastRunAt(stoppedAt);
            dataSource.setLastRunStatus(terminalStatus);
            dataSource.setLastRunAssetCount(stats.getAdded() + stats.getUpdated());
            dataSource.setUpdatedAt(stoppedAt);
            dataSourceTable.putItem(dataSource);

            emitNotification(
                    run.getDomainId(),
                    dataSource.getProjectId(),
                    projectName,
                    NotificationRole.PROJECT_CONTRIBUTOR,
                    "DATA_SOURCE_RUN",
                    "Data source run completed",
                    "Data source '" + dataSource.getName() + "' run '" + run.getId() + "' finished with status "
                            + terminalStatus + " (added=" + stats.getAdded() + ", updated=" + stats.getUpdated()
                            + ", skipped=" + stats.getSkipped() + ").",
                    "/domains/" + run.getDomainId() + "/projects/" + dataSource.getProjectId() + "/data-sources/" + dataSource.getId(),
                    Map.of("dataSourceRunId", run.getId(), "dataSourceId", dataSource.getId(), "status", terminalStatus.name()),
                    stoppedAt);
        } catch (Exception e) {
            String failedAt = Instant.now().toString();
            run.setStatus(DataSourceRunStatus.FAILED);
            run.setErrorMessage(DataSourceErrorMessage.builder()
                    .errorType("INTERNAL_SERVER_EXCEPTION")
                    .errorDetail(e.getMessage())
                    .build());
            run.setStoppedAt(failedAt);
            run.setUpdatedAt(failedAt);
            dataSourceRunTable.putItem(run);

            dataSource.setStatus(DataSourceStatus.READY);
            dataSource.setLastRunAt(failedAt);
            dataSource.setLastRunStatus(DataSourceRunStatus.FAILED);
            dataSource.setUpdatedAt(failedAt);
            dataSourceTable.putItem(dataSource);

            emitNotification(
                    run.getDomainId(),
                    dataSource.getProjectId(),
                    projectName,
                    NotificationRole.PROJECT_CONTRIBUTOR,
                    "DATA_SOURCE_RUN",
                    "Data source run failed",
                    "Data source '" + dataSource.getName() + "' run '" + run.getId() + "' failed: " + e.getMessage(),
                    "/domains/" + run.getDomainId() + "/projects/" + dataSource.getProjectId() + "/data-sources/" + dataSource.getId(),
                    Map.of("dataSourceRunId", run.getId(), "dataSourceId", dataSource.getId(), "status", DataSourceRunStatus.FAILED.name()),
                    failedAt);
        }
    }

    private void handleProvisionSubscriptionGrant(AsyncTaskMessage task) {
        SubscriptionGrant grant = subscriptionGrantTable.getItem(Key.builder().partitionValue(task.getResourceId()).build());
        if (grant == null || !task.getDomainId().equals(grant.getDomainId())) {
            return;
        }
        // Idempotent guard: already completed or failed
        if (grant.getStatus() == SubscriptionGrantOverallStatus.COMPLETED
                || grant.getStatus() == SubscriptionGrantOverallStatus.GRANT_FAILED) {
            return;
        }

        // Check target Environment readiness: if still CREATING, throw retryable exception so SQS redelivers
        Environment env = (environmentTable != null && grant.getEnvironmentId() != null)
                ? environmentTable.getItem(Key.builder().partitionValue(grant.getEnvironmentId()).build())
                : null;
        if (env != null && env.getStatus() == EnvironmentStatus.CREATING) {
            throw new IllegalStateException(
                    "Target environment '" + env.getId() + "' is still CREATING; retrying SubscriptionGrant provisioning.");
        }

        String inProgressAt = Instant.now().toString();
        // State 1: PENDING -> IN_PROGRESS
        grant.setStatus(SubscriptionGrantOverallStatus.IN_PROGRESS);
        if (grant.getAssets() != null) {
            for (SubscribedAsset sa : grant.getAssets()) {
                if (sa.getStatus() == SubscriptionGrantStatus.GRANT_PENDING) {
                    sa.setStatus(SubscriptionGrantStatus.GRANT_IN_PROGRESS);
                }
            }
        }
        grant.setUpdatedAt(inProgressAt);
        subscriptionGrantTable.putItem(grant);

        Subscription sub = (subscriptionTable != null && grant.getSubscriptionId() != null)
                ? subscriptionTable.getItem(Key.builder().partitionValue(grant.getSubscriptionId()).build())
                : null;
        String consumerProjectId = (sub != null && sub.getOwningProjectId() != null)
                ? sub.getOwningProjectId()
                : task.getProjectId();
        Project consumerProject = (projectTable != null && consumerProjectId != null)
                ? projectTable.getItem(Key.builder().partitionValue(consumerProjectId).build())
                : null;
        String consumerProjectName = (consumerProject != null) ? consumerProject.getName() : null;

        String completedAt = Instant.now().toString();
        boolean subscriptionValid = (sub != null && sub.getStatus() == SubscriptionStatus.APPROVED);
        boolean environmentValid = (env == null || env.getStatus() == EnvironmentStatus.ACTIVE);

        if (!subscriptionValid || !environmentValid) {
            String failureReason = !subscriptionValid
                    ? "Parent subscription is no longer APPROVED."
                    : "Target environment '" + env.getId() + "' is not ACTIVE (status: " + env.getStatus() + ").";
            if (grant.getAssets() != null) {
                for (SubscribedAsset sa : grant.getAssets()) {
                    sa.setStatus(SubscriptionGrantStatus.GRANT_FAILED);
                    sa.setFailureCause(FailureCause.builder().message(failureReason).build());
                    sa.setFailureTimestamp(completedAt);
                }
            }
            grant.setStatus(SubscriptionGrantOverallStatus.GRANT_FAILED);
            grant.setUpdatedAt(completedAt);
            grant.setUpdatedBy("SYSTEM");
            subscriptionGrantTable.putItem(grant);

            emitNotification(
                    grant.getDomainId(),
                    consumerProjectId,
                    consumerProjectName,
                    NotificationRole.PROJECT_SUBSCRIBER,
                    "SUBSCRIPTION_GRANT",
                    "Subscription grant failed",
                    "Subscription grant '" + grant.getId() + "' failed: " + failureReason,
                    "/domains/" + grant.getDomainId() + "/projects/" + consumerProjectId + "/subscriptions",
                    Map.of("subscriptionGrantId", grant.getId(), "subscriptionId", String.valueOf(grant.getSubscriptionId()),
                            "status", SubscriptionGrantOverallStatus.GRANT_FAILED.name()),
                    completedAt);
            return;
        }

        // State 2: IN_PROGRESS -> COMPLETED / GRANTED
        if (grant.getAssets() != null) {
            for (SubscribedAsset sa : grant.getAssets()) {
                if (sa.getStatus() == SubscriptionGrantStatus.GRANT_IN_PROGRESS
                        || sa.getStatus() == SubscriptionGrantStatus.GRANT_PENDING) {
                    sa.setStatus(SubscriptionGrantStatus.GRANTED);
                    sa.setGrantedTimestamp(completedAt);
                    sa.setFailureCause(null);
                    sa.setFailureTimestamp(null);
                }
            }
        }
        grant.setStatus(SubscriptionGrantOverallStatus.COMPLETED);
        grant.setUpdatedAt(completedAt);
        grant.setUpdatedBy("SYSTEM");
        subscriptionGrantTable.putItem(grant);

        emitNotification(
                grant.getDomainId(),
                consumerProjectId,
                consumerProjectName,
                NotificationRole.PROJECT_SUBSCRIBER,
                "SUBSCRIPTION_GRANT",
                "Subscription grant completed",
                "Subscription grant '" + grant.getId() + "' for listing '" + grant.getSubscribedListingId()
                        + "' is now COMPLETED.",
                "/domains/" + grant.getDomainId() + "/projects/" + consumerProjectId + "/subscriptions",
                Map.of("subscriptionGrantId", grant.getId(), "subscriptionId", String.valueOf(grant.getSubscriptionId()),
                        "status", SubscriptionGrantOverallStatus.COMPLETED.name()),
                completedAt);
    }

    private void emitNotification(
            String domainId,
            String projectId,
            String projectName,
            NotificationRole role,
            String subject,
            String title,
            String message,
            String actionLink,
            Map<String, String> metadata,
            String now) {
        if (notificationTable == null) {
            return;
        }
        NotificationResource resource = (projectId != null)
                ? NotificationResource.builder()
                        .type(NotificationResourceType.PROJECT)
                        .id(projectId)
                        .name(projectName)
                        .build()
                : null;
        Notification notification = Notification.builder()
                .id(IdUtils.generateNotificationId())
                .domainIdentifier(domainId)
                .type(NotificationType.EVENT)
                .title(title)
                .message(message)
                .topic(Topic.builder()
                        .subject(subject)
                        .resource(resource)
                        .role(role)
                        .build())
                .actionLink(actionLink)
                .creationTimestamp(now)
                .lastUpdatedTimestamp(now)
                .metadata(metadata)
                .build();
        notificationTable.putItem(notification);
    }

    private void logWorkerEvent(
            Context context,
            String messageId,
            AsyncTaskMessage task,
            String outcome,
            String error,
            long startNanos) {
        if (context == null || context.getLogger() == null) {
            return;
        }
        try {
            Map<String, Object> log = new LinkedHashMap<>();
            log.put("component", "AsyncControlPlaneWorker");
            log.put("messageId", messageId);
            log.put("taskType", task != null && task.getTaskType() != null ? task.getTaskType().name() : null);
            log.put("domainId", task != null ? task.getDomainId() : null);
            log.put("resourceId", task != null ? task.getResourceId() : null);
            log.put("outcome", outcome);
            if (error != null) {
                log.put("error", error);
            }
            log.put("durationMs", (System.nanoTime() - startNanos) / 1_000_000L);
            context.getLogger().log(mapper.writeValueAsString(log) + "\n");
        } catch (Exception ignored) {
            // Never fail worker processing due to logging
        }
    }
}
