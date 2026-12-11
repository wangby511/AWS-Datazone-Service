package com.example.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.handler.api.asset.*;
import com.example.handler.api.assetfilter.*;
import com.example.handler.api.assettype.*;
import com.example.handler.api.dataproduct.*;
import com.example.handler.api.datasource.*;
import com.example.handler.api.domain.*;
import com.example.handler.api.domainunit.*;
import com.example.handler.api.environment.*;
import com.example.handler.api.environmentprofile.*;
import com.example.handler.api.formtype.*;
import com.example.handler.api.glossary.*;
import com.example.handler.api.membership.*;
import com.example.handler.api.notification.*;
import com.example.handler.api.project.*;
import com.example.handler.api.subscription.*;
import com.example.handler.api.userprofile.*;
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
import com.example.model.IdempotencyRecord;
import com.example.model.Notification;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.AsyncTaskPublisher;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.CallerContextUtils.AuthMode;
import com.example.utils.CallerContextUtils.CallerIdentity;
import com.example.utils.IdempotencyManager;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class EnvironmentDispatcher implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final RouteRouter router = new RouteRouter();
    private final ObjectMapper objectMapper;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final IdempotencyManager idempotencyManager;
    private final AuthMode authMode;

    public EnvironmentDispatcher() {
        DynamoDbClient ddb = DynamoDbClient.builder().build();
        DynamoDbEnhancedClient enhancedClient = DynamoDbEnhancedClient.builder().dynamoDbClient(ddb).build();
        this.objectMapper = createDefaultObjectMapper();

        DynamoDbTable<Domain> domainTable = enhancedClient.table(
                System.getenv("DOMAIN_TABLE_NAME"), TableSchema.fromBean(Domain.class));
        DynamoDbTable<Project> projTable = enhancedClient.table(
                System.getenv("PROJ_TABLE_NAME"), TableSchema.fromBean(Project.class));
        DynamoDbTable<EnvironmentProfile> envProfileTable = enhancedClient.table(
                System.getenv("ENV_PROFILE_TABLE_NAME"), TableSchema.fromBean(EnvironmentProfile.class));
        DynamoDbTable<Environment> environmentTable = enhancedClient.table(
                System.getenv("ENV_TABLE_NAME"), TableSchema.fromBean(Environment.class));
        DynamoDbTable<Asset> assetTable = enhancedClient.table(
                System.getenv("ASSET_TABLE_NAME"), TableSchema.fromBean(Asset.class));
        DynamoDbTable<DataSource> dataSourceTable = enhancedClient.table(
                System.getenv("DATA_SOURCE_TABLE_NAME"), TableSchema.fromBean(DataSource.class));
        DynamoDbTable<DataSourceRun> dataSourceRunTable = enhancedClient.table(
                System.getenv("DATA_SOURCE_RUN_TABLE_NAME"), TableSchema.fromBean(DataSourceRun.class));
        DynamoDbTable<SubscriptionTarget> subscriptionTargetTable = enhancedClient.table(
                System.getenv("SUBSCRIPTION_TARGET_TABLE_NAME"), TableSchema.fromBean(SubscriptionTarget.class));
        DynamoDbTable<SubscriptionRequest> subscriptionRequestTable = enhancedClient.table(
                System.getenv("SUBSCRIPTION_REQUEST_TABLE_NAME"), TableSchema.fromBean(SubscriptionRequest.class));
        DynamoDbTable<Subscription> subscriptionTable = enhancedClient.table(
                System.getenv("SUBSCRIPTION_TABLE_NAME"), TableSchema.fromBean(Subscription.class));
        DynamoDbTable<SubscriptionGrant> subscriptionGrantTable = enhancedClient.table(
                System.getenv("SUBSCRIPTION_GRANT_TABLE_NAME"), TableSchema.fromBean(SubscriptionGrant.class));
        DynamoDbTable<UserProfile> userProfileTable = enhancedClient.table(
                System.getenv("USER_PROFILE_TABLE_NAME"), TableSchema.fromBean(UserProfile.class));
        DynamoDbTable<ProjectMembership> projectMembershipTable = enhancedClient.table(
                System.getenv("PROJECT_MEMBERSHIP_TABLE_NAME"), TableSchema.fromBean(ProjectMembership.class));
        DynamoDbTable<DomainUnit> domainUnitTable = enhancedClient.table(
                System.getenv("DOMAIN_UNIT_TABLE_NAME"), TableSchema.fromBean(DomainUnit.class));
        DynamoDbTable<FormType> formTypeTable = enhancedClient.table(
                System.getenv("FORM_TYPE_TABLE_NAME"), TableSchema.fromBean(FormType.class));
        DynamoDbTable<AssetType> assetTypeTable = enhancedClient.table(
                System.getenv("ASSET_TYPE_TABLE_NAME"), TableSchema.fromBean(AssetType.class));
        DynamoDbTable<Glossary> glossaryTable = enhancedClient.table(
                System.getenv("GLOSSARY_TABLE_NAME"), TableSchema.fromBean(Glossary.class));
        DynamoDbTable<GlossaryTerm> glossaryTermTable = enhancedClient.table(
                System.getenv("GLOSSARY_TERM_TABLE_NAME"), TableSchema.fromBean(GlossaryTerm.class));
        DynamoDbTable<DataProduct> dataProductTable = enhancedClient.table(
                System.getenv("DATA_PRODUCT_TABLE_NAME"), TableSchema.fromBean(DataProduct.class));
        DynamoDbTable<AssetFilter> assetFilterTable = enhancedClient.table(
                System.getenv("ASSET_FILTER_TABLE_NAME"), TableSchema.fromBean(AssetFilter.class));

        String idempotencyTableName = System.getenv("IDEMPOTENCY_TABLE_NAME");
        DynamoDbTable<IdempotencyRecord> idempotencyTable = (idempotencyTableName != null && !idempotencyTableName.isBlank())
                ? enhancedClient.table(idempotencyTableName, TableSchema.fromBean(IdempotencyRecord.class))
                : null;

        String notificationTableName = System.getenv(Constants.NOTIFICATION_TABLE_ENV);
        DynamoDbTable<Notification> notificationTable = (notificationTableName != null && !notificationTableName.isBlank())
                ? enhancedClient.table(notificationTableName, TableSchema.fromBean(Notification.class))
                : null;

        String asyncQueueUrl = System.getenv(Constants.ASYNC_TASK_QUEUE_URL_ENV);
        AsyncTaskPublisher asyncTaskPublisher = (asyncQueueUrl != null && !asyncQueueUrl.isBlank())
                ? new AsyncTaskPublisher.SqsAsyncTaskPublisher(SqsClient.builder().build(), asyncQueueUrl, this.objectMapper)
                : AsyncTaskPublisher.disabled();

        this.userProfileTable = userProfileTable;
        this.idempotencyManager = new IdempotencyManager(idempotencyTable);
        this.authMode = CallerContextUtils.resolveConfiguredAuthMode();

        registerHandlers(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                dataProductTable, assetFilterTable, notificationTable, asyncTaskPublisher, objectMapper);
    }

    public EnvironmentDispatcher(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            ObjectMapper objectMapper) {
        this(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                dataProductTable, assetFilterTable, null, objectMapper);
    }

    public EnvironmentDispatcher(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<IdempotencyRecord> idempotencyTable,
            ObjectMapper objectMapper) {
        this(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                dataProductTable, assetFilterTable, idempotencyTable, AuthMode.HYBRID, objectMapper);
    }

    public EnvironmentDispatcher(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<IdempotencyRecord> idempotencyTable,
            AuthMode authMode,
            ObjectMapper objectMapper) {
        this(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                dataProductTable, assetFilterTable, idempotencyTable, null, AsyncTaskPublisher.disabled(),
                authMode, objectMapper);
    }

    public EnvironmentDispatcher(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<IdempotencyRecord> idempotencyTable,
            DynamoDbTable<Notification> notificationTable,
            AsyncTaskPublisher asyncTaskPublisher,
            AuthMode authMode,
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.userProfileTable = userProfileTable;
        this.idempotencyManager = new IdempotencyManager(idempotencyTable);
        this.authMode = (authMode != null) ? authMode : AuthMode.HYBRID;
        registerHandlers(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                dataProductTable, assetFilterTable, notificationTable,
                (asyncTaskPublisher != null) ? asyncTaskPublisher : AsyncTaskPublisher.disabled(),
                objectMapper);
    }

    public static ObjectMapper createDefaultObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    private void register(String uri, String method, RouteHandler handler) {
        router.register(uri, method, handler);
    }

    RouteRouter getRouter() {
        return router;
    }

    private void registerHandlers(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<Notification> notificationTable,
            AsyncTaskPublisher asyncTaskPublisher,
            ObjectMapper mapper) {

        // Domain API (/v2/domains)
        register("/v2/domains", "POST", new CreateDomain(domainTable, domainUnitTable, mapper));
        register("/v2/domains", "GET", new ListDomains(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "GET", new GetDomain(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "PUT", new UpdateDomain(domainTable, domainUnitTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}", "DELETE",
                new DeleteDomain(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                        dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                        subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                        domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                        dataProductTable, assetFilterTable, notificationTable, mapper));

        // Project & ProjectMembership API
        register("/v2/domains/{domainIdentifier}/projects", "POST",
                new CreateProject(projTable, domainTable, domainUnitTable, projectMembershipTable,
                        userProfileTable, glossaryTermTable, glossaryTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects", "GET",
                new ListProjects(projTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "GET", new GetProject(projTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "PATCH",
                new UpdateProject(projTable, domainTable, projectMembershipTable, userProfileTable,
                        glossaryTermTable, glossaryTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "DELETE",
                new DeleteProject(projTable, environmentTable, envProfileTable, assetTable, dataSourceTable,
                        subscriptionTargetTable, subscriptionTable, subscriptionRequestTable,
                        projectMembershipTable, userProfileTable, formTypeTable, assetTypeTable, glossaryTable,
                        dataProductTable, mapper));

        register("/v2/domains/{domainIdentifier}/projects/{identifier}/createMembership", "POST",
                new CreateProjectMembership(projectMembershipTable, projTable, domainTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}/deleteMembership", "POST",
                new DeleteProjectMembership(projectMembershipTable, projTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}/memberships", "GET",
                new ListProjectMemberships(projectMembershipTable, projTable, mapper));

        // UserProfile API
        register("/v2/domains/{domainIdentifier}/user-profiles", "POST",
                new CreateUserProfile(userProfileTable, domainTable, domainUnitTable, mapper));
        register("/v2/domains/{domainIdentifier}/user-profiles/{userIdentifier}", "GET",
                new GetUserProfile(userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/user-profiles/{userIdentifier}", "PUT",
                new UpdateUserProfile(userProfileTable, domainTable, projectMembershipTable, domainUnitTable, mapper));
        register("/v2/domains/{domainIdentifier}/search-user-profiles", "POST",
                new SearchUserProfiles(userProfileTable, domainTable, mapper));

        // DomainUnit & EntityOwner API
        register("/v2/domains/{domainIdentifier}/domain-units", "POST",
                new CreateDomainUnit(domainUnitTable, domainTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/domain-units", "GET",
                new ListDomainUnitsForParent(domainUnitTable, mapper));
        register("/v2/domains/{domainIdentifier}/domain-units/{identifier}", "GET",
                new GetDomainUnit(domainUnitTable, mapper));
        register("/v2/domains/{domainIdentifier}/domain-units/{identifier}", "PUT",
                new UpdateDomainUnit(domainUnitTable, domainTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/domain-units/{identifier}", "DELETE",
                new DeleteDomainUnit(domainUnitTable, domainTable, projTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/addOwner", "POST",
                new AddEntityOwner(domainUnitTable, domainTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/removeOwner", "POST",
                new RemoveEntityOwner(domainUnitTable, userProfileTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/owners", "GET",
                new ListEntityOwners(domainUnitTable, mapper));

        // EnvironmentProfile API
        register("/v2/domains/{domainIdentifier}/environment-profiles", "POST",
                new CreateEnvironmentProfile(envProfileTable, domainTable, projTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles", "GET",
                new ListEnvironmentProfiles(envProfileTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", "GET",
                new GetEnvironmentProfile(envProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", "PUT",
                new UpdateEnvironmentProfile(envProfileTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", "DELETE",
                new DeleteEnvironmentProfile(envProfileTable, environmentTable, projectMembershipTable, userProfileTable, mapper));

        // Environment & SubscriptionTarget API
        register("/v2/domains/{domainIdentifier}/environments", "POST",
                new CreateEnvironment(environmentTable, domainTable, projTable, envProfileTable,
                        projectMembershipTable, userProfileTable, asyncTaskPublisher, mapper));
        register("/v2/domains/{domainIdentifier}/environments", "GET",
                new ListEnvironments(environmentTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}", "GET",
                new GetEnvironment(environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}", "PATCH",
                new UpdateEnvironment(environmentTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}", "DELETE",
                new DeleteEnvironment(environmentTable, dataSourceTable, subscriptionTargetTable, subscriptionGrantTable,
                        projectMembershipTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets", "POST",
                new CreateSubscriptionTarget(subscriptionTargetTable, domainTable, environmentTable,
                        projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets", "GET",
                new ListSubscriptionTargets(subscriptionTargetTable, environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", "GET",
                new GetSubscriptionTarget(subscriptionTargetTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", "PATCH",
                new UpdateSubscriptionTarget(subscriptionTargetTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", "DELETE",
                new DeleteSubscriptionTarget(subscriptionTargetTable, subscriptionGrantTable, projectMembershipTable, userProfileTable, mapper));

        // Asset, Listing & Search API
        register("/v2/domains/{domainIdentifier}/assets", "POST",
                new CreateAsset(assetTable, domainTable, projTable, projectMembershipTable, userProfileTable,
                        assetTypeTable, formTypeTable, glossaryTermTable, glossaryTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{identifier}", "GET",
                new GetAsset(assetTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{identifier}", "DELETE",
                new DeleteAsset(assetTable, subscriptionTable, projectMembershipTable, userProfileTable,
                        dataProductTable, assetFilterTable, subscriptionGrantTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{identifier}/revisions", "POST",
                new CreateAssetRevision(assetTable, domainTable, projTable, projectMembershipTable, userProfileTable,
                        assetTypeTable, formTypeTable, glossaryTermTable, glossaryTable, assetFilterTable, mapper));
        register("/v2/domains/{domainIdentifier}/listings/change-set", "POST",
                new CreateListingChangeSet(assetTable, domainTable, projectMembershipTable, userProfileTable,
                        dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/listings/search", "POST",
                new SearchListings(assetTable, domainTable, dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/listings/{identifier}", "GET",
                new GetListing(assetTable, dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/search", "POST",
                new SearchAssets(assetTable, domainTable, glossaryTable, glossaryTermTable, dataProductTable, mapper));

        // DataProduct API (/v2/domains/{domainIdentifier}/data-products)
        register("/v2/domains/{domainIdentifier}/data-products", "POST",
                new CreateDataProduct(dataProductTable, assetTable, domainTable, projTable, formTypeTable,
                        glossaryTermTable, glossaryTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-products/{identifier}", "GET",
                new GetDataProduct(dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-products/{identifier}/revisions", "POST",
                new CreateDataProductRevision(dataProductTable, assetTable, domainTable, projTable, formTypeTable,
                        glossaryTermTable, glossaryTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-products/{identifier}/revisions", "GET",
                new ListDataProductRevisions(dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-products/{identifier}", "DELETE",
                new DeleteDataProduct(dataProductTable, subscriptionTable, projectMembershipTable, userProfileTable, mapper));

        // AssetFilter API (/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters)
        register("/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters", "POST",
                new CreateAssetFilter(assetFilterTable, assetTable, domainTable, projTable,
                        projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters", "GET",
                new ListAssetFilters(assetFilterTable, assetTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}", "GET",
                new GetAssetFilter(assetFilterTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}", "PATCH",
                new UpdateAssetFilter(assetFilterTable, assetTable, domainTable, projTable,
                        projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}", "DELETE",
                new DeleteAssetFilter(assetFilterTable, assetTable, subscriptionGrantTable,
                        projectMembershipTable, userProfileTable, mapper));

        // FormType, AssetType & SearchTypes API
        register("/v2/domains/{domainIdentifier}/form-types", "POST",
                new CreateFormType(formTypeTable, domainTable, projTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/form-types/{formTypeIdentifier}", "GET",
                new GetFormType(formTypeTable, mapper));
        register("/v2/domains/{domainIdentifier}/form-types/{formTypeIdentifier}", "DELETE",
                new DeleteFormType(formTypeTable, assetTypeTable, assetTable, dataProductTable,
                        projectMembershipTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/asset-types", "POST",
                new CreateAssetType(assetTypeTable, formTypeTable, domainTable, projTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/asset-types/{identifier}", "GET",
                new GetAssetType(assetTypeTable, mapper));
        register("/v2/domains/{domainIdentifier}/asset-types/{identifier}", "DELETE",
                new DeleteAssetType(assetTypeTable, assetTable, projectMembershipTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/types-search", "POST",
                new SearchTypes(assetTypeTable, formTypeTable, domainTable, mapper));

        // Glossary & GlossaryTerm API
        register("/v2/domains/{domainIdentifier}/glossaries", "POST",
                new CreateGlossary(glossaryTable, domainTable, projTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/glossaries/{identifier}", "GET",
                new GetGlossary(glossaryTable, mapper));
        register("/v2/domains/{domainIdentifier}/glossaries/{identifier}", "PATCH",
                new UpdateGlossary(glossaryTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/glossaries/{identifier}", "DELETE",
                new DeleteGlossary(glossaryTable, glossaryTermTable, projectMembershipTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/glossary-terms", "POST",
                new CreateGlossaryTerm(glossaryTermTable, glossaryTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/glossary-terms/{identifier}", "GET",
                new GetGlossaryTerm(glossaryTermTable, mapper));
        register("/v2/domains/{domainIdentifier}/glossary-terms/{identifier}", "PATCH",
                new UpdateGlossaryTerm(glossaryTermTable, glossaryTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/glossary-terms/{identifier}", "DELETE",
                new DeleteGlossaryTerm(glossaryTermTable, glossaryTable, assetTable, projTable, dataProductTable,
                        projectMembershipTable, userProfileTable, mapper));

        // DataSource & DataSourceRun API
        register("/v2/domains/{domainIdentifier}/data-sources", "POST",
                new CreateDataSource(dataSourceTable, domainTable, projTable, environmentTable,
                        projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources", "GET",
                new ListDataSources(dataSourceTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}", "GET",
                new GetDataSource(dataSourceTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}", "PATCH",
                new UpdateDataSource(dataSourceTable, domainTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}", "DELETE",
                new DeleteDataSource(dataSourceTable, dataSourceRunTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}/runs", "POST",
                new StartDataSourceRun(dataSourceTable, dataSourceRunTable, assetTable, domainTable,
                        projectMembershipTable, userProfileTable, asyncTaskPublisher, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}/runs", "GET",
                new ListDataSourceRuns(dataSourceRunTable, dataSourceTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-source-runs/{identifier}", "GET",
                new GetDataSourceRun(dataSourceRunTable, mapper));

        // SubscriptionRequest, Subscription & SubscriptionGrant API
        register("/v2/domains/{domainIdentifier}/subscription-requests", "POST",
                new CreateSubscriptionRequest(subscriptionRequestTable, subscriptionTable, assetTable,
                        domainTable, projTable, projectMembershipTable, userProfileTable, dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests", "GET",
                new ListSubscriptionRequests(subscriptionRequestTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", "GET",
                new GetSubscriptionRequestDetails(subscriptionRequestTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", "PATCH",
                new UpdateSubscriptionRequest(subscriptionRequestTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", "DELETE",
                new DeleteSubscriptionRequest(subscriptionRequestTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}/accept", "PUT",
                new AcceptSubscriptionRequest(subscriptionRequestTable, subscriptionTable, subscriptionTargetTable,
                        subscriptionGrantTable, assetTable, domainTable, projTable, projectMembershipTable,
                        userProfileTable, dataProductTable, assetFilterTable, asyncTaskPublisher, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}/reject", "PUT",
                new RejectSubscriptionRequest(subscriptionRequestTable, projectMembershipTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/subscriptions", "GET",
                new ListSubscriptions(subscriptionTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscriptions/{identifier}/cancel", "PUT",
                new CancelSubscription(subscriptionTable, subscriptionGrantTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscriptions/{identifier}/revoke", "PUT",
                new RevokeSubscription(subscriptionTable, subscriptionGrantTable, projectMembershipTable, userProfileTable, mapper));

        register("/v2/domains/{domainIdentifier}/subscription-grants", "POST",
                new CreateSubscriptionGrant(subscriptionGrantTable, subscriptionTable, subscriptionTargetTable,
                        assetTable, domainTable, environmentTable, projectMembershipTable, userProfileTable,
                        dataProductTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants", "GET",
                new ListSubscriptionGrants(subscriptionGrantTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}", "GET",
                new GetSubscriptionGrant(subscriptionGrantTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}", "DELETE",
                new DeleteSubscriptionGrant(subscriptionGrantTable, environmentTable, projectMembershipTable, userProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}/status/{assetIdentifier}", "PATCH",
                new UpdateSubscriptionGrantStatus(subscriptionGrantTable, environmentTable, projectMembershipTable, userProfileTable, mapper));

        // Notification API (/v2/domains/{domainIdentifier}/notifications)
        register("/v2/domains/{domainIdentifier}/notifications", "GET",
                new ListNotifications(notificationTable, domainTable, mapper));
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent request, Context context) {
        long startNanos = System.nanoTime();
        String requestId = ResponseUtils.resolveRequestId(request, context);
        String httpMethod = (request != null) ? request.getHttpMethod() : null;
        String displayPath = (request != null) ? resolveEffectivePath(request) : null;
        boolean idempotentReplay = false;
        APIGatewayProxyResponseEvent response;

        try {
            if (request == null) {
                response = ResponseUtils.validationError("Request cannot be null.", objectMapper);
            } else {
                String resourcePath = request.getResource();

                // 1. Exact resource template match (backward compatible with explicit API Gateway routes & existing unit tests)
                Map<String, RouteHandler> exactMethods = router.getExactTemplateHandlers(resourcePath);
                if (exactMethods != null) {
                    String scopePath = (displayPath != null && !displayPath.isBlank()) ? displayPath : resourcePath;
                    DispatchOutcome outcome = dispatch(exactMethods, httpMethod, scopePath, request);
                    response = outcome.response();
                    idempotentReplay = outcome.replay();
                } else {
                    // 2. Dynamic path match for API Gateway {proxy+} integration (e.g. /v2/{proxy+})
                    RouteRouter.RouteMatch match = router.matchPath(displayPath);
                    if (match != null) {
                        Map<String, String> mergedParams = new HashMap<>();
                        if (request.getPathParameters() != null) {
                            mergedParams.putAll(request.getPathParameters());
                        }
                        mergedParams.putAll(match.getPathParameters());
                        request.setPathParameters(mergedParams);
                        DispatchOutcome outcome = dispatch(match.getMethodHandlers(), httpMethod, displayPath, request);
                        response = outcome.response();
                        idempotentReplay = outcome.replay();
                    } else {
                        String notFoundPath = (displayPath != null && !displayPath.isBlank()) ? displayPath : resourcePath;
                        response = ResponseUtils.notFoundError("Resource Not Found: " + notFoundPath, objectMapper);
                    }
                }
            }
        } catch (Throwable t) {
            response = ResponseUtils.internalError("Unhandled server error: " + t.getMessage(), objectMapper);
        }

        CallerIdentity callerIdentity = CallerContextUtils.resolveCallerIdentity(request, authMode);
        ResponseUtils.withRequestId(response, requestId);
        logAccessEvent(context, requestId, httpMethod, displayPath,
                callerIdentity, response, idempotentReplay, startNanos);
        return response;
    }

    private record DispatchOutcome(APIGatewayProxyResponseEvent response, boolean replay) {}

    private DispatchOutcome dispatch(
            Map<String, RouteHandler> methodMap,
            String httpMethod,
            String normalizedPath,
            APIGatewayProxyRequestEvent request) {
        RouteHandler handler = (httpMethod != null) ? methodMap.get(httpMethod) : null;
        if (handler == null) {
            return new DispatchOutcome(
                    ResponseUtils.error(405, "MethodNotAllowedException", "Method Not Allowed: " + httpMethod, objectMapper),
                    false);
        }

        // Resolve verified caller identity (IAM SigV4 requestContext.identity.userArn always takes precedence)
        CallerIdentity identity = CallerContextUtils.resolveCallerIdentity(request, authMode);
        if (authMode == AuthMode.SIGV4_STRICT && !identity.isVerifiedSigV4()) {
            return new DispatchOutcome(
                    ResponseUtils.accessDeniedError(
                            "Access denied: valid AWS IAM SigV4 caller identity (requestContext.identity.userArn) is required.",
                            objectMapper),
                    false);
        }

        // Domain-level caller status gate: block DEACTIVATED / NOT_ASSIGNED callers across all domain-scoped APIs
        Map<String, String> pathParams = request.getPathParameters();
        String domainId = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
        if (domainId != null && !domainId.isBlank()) {
            String inactiveErr = AuthorizationUtils.checkActiveCallerProfile(identity, domainId, userProfileTable);
            if (inactiveErr != null) {
                return new DispatchOutcome(ResponseUtils.accessDeniedError(inactiveErr, objectMapper), false);
            }
        }

        // Protocol-level clientToken idempotency interception for mutating requests (POST/PUT/PATCH/DELETE)
        String callerId = identity.principalId();
        String scopePath = buildIdempotencyScopePath(normalizedPath, pathParams);
        IdempotencyManager.ExtractionResult extraction = idempotencyManager.extractAndValidate(
                callerId, httpMethod, scopePath, request.getQueryStringParameters(), request.getBody(), objectMapper);
        if (extraction.validationError() != null) {
            return new DispatchOutcome(extraction.validationError(), false);
        }
        IdempotencyManager.TokenContext tokenCtx = extraction.context();
        if (tokenCtx != null && idempotencyManager.isEnabled()) {
            IdempotencyManager.LookupResult lookup = idempotencyManager.lookup(tokenCtx, objectMapper);
            if (lookup != null) {
                return new DispatchOutcome(lookup.response(), lookup.replay());
            }
        }

        APIGatewayProxyResponseEvent response = handler.handle(request);
        if (tokenCtx != null && idempotencyManager.isEnabled()) {
            idempotencyManager.recordSuccess(tokenCtx, response);
        }
        return new DispatchOutcome(response, false);
    }

    private String buildIdempotencyScopePath(String normalizedPath, Map<String, String> pathParams) {
        if (normalizedPath == null) {
            return "";
        }
        // Substitute template labels when called via explicit API Gateway resource template without concrete path
        if (normalizedPath.contains("{") && pathParams != null && !pathParams.isEmpty()) {
            String resolved = normalizedPath;
            for (Map.Entry<String, String> entry : pathParams.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    resolved = resolved.replace("{" + entry.getKey() + "}", entry.getValue());
                }
            }
            return resolved;
        }
        return normalizedPath;
    }

    private void logAccessEvent(
            Context context,
            String requestId,
            String httpMethod,
            String path,
            CallerIdentity identity,
            APIGatewayProxyResponseEvent response,
            boolean idempotentReplay,
            long startNanos) {
        if (context == null || context.getLogger() == null) {
            return;
        }
        try {
            Map<String, Object> event = new LinkedHashMap<>();
            event.put("requestId", requestId);
            event.put("httpMethod", httpMethod);
            event.put("path", path);
            event.put("caller", identity != null ? identity.principalId() : null);
            event.put("authSource", identity != null ? identity.authSource().name() : null);
            if (identity != null && identity.accountId() != null) {
                event.put("callerAccountId", identity.accountId());
            }
            if (identity != null && identity.canonicalRoleArn() != null) {
                event.put("canonicalRoleArn", identity.canonicalRoleArn());
            }
            event.put("statusCode", response != null ? response.getStatusCode() : null);
            event.put("idempotentReplay", idempotentReplay);
            event.put("durationMs", (System.nanoTime() - startNanos) / 1_000_000L);
            context.getLogger().log(objectMapper.writeValueAsString(event) + "\n");
        } catch (Exception ignored) {
            // Never fail a request due to logging serialization
        }
    }

    private String resolveEffectivePath(APIGatewayProxyRequestEvent request) {
        String path = request.getPath();
        if (path != null && !path.isBlank()) {
            // Strip stage prefix if present on non-/v2 prefixed gateway events (e.g. "/personal/v2/domains")
            if (!path.startsWith("/v2/") && !"/v2".equals(path) && request.getRequestContext() != null) {
                String stage = request.getRequestContext().getStage();
                if (stage != null && !stage.isBlank()) {
                    String stagePrefix = "/" + stage + "/";
                    if (path.startsWith(stagePrefix)) {
                        path = path.substring(stagePrefix.length() - 1);
                    }
                }
            }
            return path;
        }

        // Fallback: reconstruct from API Gateway {proxy+} path parameter if event.path was omitted
        Map<String, String> pathParams = request.getPathParameters();
        if (pathParams != null && pathParams.get("proxy") != null) {
            String proxy = pathParams.get("proxy");
            String resource = request.getResource();
            if (resource != null && resource.contains("{proxy+}")) {
                return resource.replace("{proxy+}", proxy);
            }
            return proxy.startsWith("/") ? proxy : "/" + proxy;
        }

        return request.getResource();
    }
}
