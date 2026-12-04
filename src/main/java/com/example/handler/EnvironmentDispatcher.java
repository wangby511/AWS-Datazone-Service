package com.example.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.api.RouteHandler;
import com.example.handler.api.asset.*;
import com.example.handler.api.datasource.*;
import com.example.handler.api.domain.*;
import com.example.handler.api.environment.*;
import com.example.handler.api.environmentprofile.*;
import com.example.handler.api.project.*;
import com.example.handler.api.subscription.*;
import com.example.model.Asset;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.HashMap;
import java.util.Map;

public class EnvironmentDispatcher implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final Map<String, Map<String, RouteHandler>> handlers = new HashMap<>();
    private final ObjectMapper objectMapper;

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

        registerHandlers(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, objectMapper);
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
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        registerHandlers(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, objectMapper);
    }

    public static ObjectMapper createDefaultObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    private void register(String uri, String method, RouteHandler handler) {
        handlers.computeIfAbsent(uri, k -> new HashMap<>()).put(method, handler);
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
            ObjectMapper mapper) {

        // Domain API (/v2/domains)
        register("/v2/domains", "POST", new CreateDomain(domainTable, mapper));
        register("/v2/domains", "GET", new ListDomains(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "GET", new GetDomain(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "PUT", new UpdateDomain(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "DELETE",
                new DeleteDomain(domainTable, projTable, envProfileTable, environmentTable, assetTable,
                        dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                        subscriptionTable, subscriptionGrantTable, mapper));

        // Project API (/v2/domains/{domainIdentifier}/projects)
        register("/v2/domains/{domainIdentifier}/projects", "POST", new CreateProject(projTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects", "GET", new ListProjects(projTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "GET", new GetProject(projTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "PATCH", new UpdateProject(projTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "DELETE",
                new DeleteProject(projTable, environmentTable, envProfileTable, assetTable, dataSourceTable,
                        subscriptionTargetTable, subscriptionTable, subscriptionRequestTable, mapper));

        // EnvironmentProfile API
        register("/v2/domains/{domainIdentifier}/environment-profiles", "POST",
                new CreateEnvironmentProfile(envProfileTable, domainTable, projTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles", "GET",
                new ListEnvironmentProfiles(envProfileTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", "GET",
                new GetEnvironmentProfile(envProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", "PUT",
                new UpdateEnvironmentProfile(envProfileTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", "DELETE",
                new DeleteEnvironmentProfile(envProfileTable, environmentTable, mapper));

        // Environment & SubscriptionTarget API
        register("/v2/domains/{domainIdentifier}/environments", "POST",
                new CreateEnvironment(environmentTable, domainTable, projTable, envProfileTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments", "GET",
                new ListEnvironments(environmentTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}", "GET",
                new GetEnvironment(environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}", "PATCH",
                new UpdateEnvironment(environmentTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}", "DELETE",
                new DeleteEnvironment(environmentTable, dataSourceTable, subscriptionTargetTable, subscriptionGrantTable, mapper));

        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets", "POST",
                new CreateSubscriptionTarget(subscriptionTargetTable, domainTable, environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets", "GET",
                new ListSubscriptionTargets(subscriptionTargetTable, environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", "GET",
                new GetSubscriptionTarget(subscriptionTargetTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", "PATCH",
                new UpdateSubscriptionTarget(subscriptionTargetTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", "DELETE",
                new DeleteSubscriptionTarget(subscriptionTargetTable, subscriptionGrantTable, mapper));

        // Asset, Listing & Search API
        register("/v2/domains/{domainIdentifier}/assets", "POST",
                new CreateAsset(assetTable, domainTable, projTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{identifier}", "GET",
                new GetAsset(assetTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{identifier}", "DELETE",
                new DeleteAsset(assetTable, subscriptionTable, mapper));
        register("/v2/domains/{domainIdentifier}/assets/{identifier}/revisions", "POST",
                new CreateAssetRevision(assetTable, domainTable, projTable, mapper));
        register("/v2/domains/{domainIdentifier}/listings/change-set", "POST",
                new CreateListingChangeSet(assetTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/listings/search", "POST",
                new SearchListings(assetTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/listings/{identifier}", "GET",
                new GetListing(assetTable, mapper));
        register("/v2/domains/{domainIdentifier}/search", "POST",
                new SearchAssets(assetTable, domainTable, mapper));

        // DataSource & DataSourceRun API
        register("/v2/domains/{domainIdentifier}/data-sources", "POST",
                new CreateDataSource(dataSourceTable, domainTable, projTable, environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources", "GET",
                new ListDataSources(dataSourceTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}", "GET",
                new GetDataSource(dataSourceTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}", "PATCH",
                new UpdateDataSource(dataSourceTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}", "DELETE",
                new DeleteDataSource(dataSourceTable, dataSourceRunTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}/runs", "POST",
                new StartDataSourceRun(dataSourceTable, dataSourceRunTable, assetTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-sources/{identifier}/runs", "GET",
                new ListDataSourceRuns(dataSourceRunTable, dataSourceTable, mapper));
        register("/v2/domains/{domainIdentifier}/data-source-runs/{identifier}", "GET",
                new GetDataSourceRun(dataSourceRunTable, mapper));

        // SubscriptionRequest, Subscription & SubscriptionGrant API
        register("/v2/domains/{domainIdentifier}/subscription-requests", "POST",
                new CreateSubscriptionRequest(subscriptionRequestTable, subscriptionTable, assetTable, domainTable, projTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests", "GET",
                new ListSubscriptionRequests(subscriptionRequestTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", "GET",
                new GetSubscriptionRequestDetails(subscriptionRequestTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", "PATCH",
                new UpdateSubscriptionRequest(subscriptionRequestTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", "DELETE",
                new DeleteSubscriptionRequest(subscriptionRequestTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}/accept", "PUT",
                new AcceptSubscriptionRequest(subscriptionRequestTable, subscriptionTable, subscriptionTargetTable,
                        subscriptionGrantTable, assetTable, domainTable, projTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-requests/{identifier}/reject", "PUT",
                new RejectSubscriptionRequest(subscriptionRequestTable, mapper));

        register("/v2/domains/{domainIdentifier}/subscriptions", "GET",
                new ListSubscriptions(subscriptionTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscriptions/{identifier}/cancel", "PUT",
                new CancelSubscription(subscriptionTable, subscriptionGrantTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscriptions/{identifier}/revoke", "PUT",
                new RevokeSubscription(subscriptionTable, subscriptionGrantTable, mapper));

        register("/v2/domains/{domainIdentifier}/subscription-grants", "POST",
                new CreateSubscriptionGrant(subscriptionGrantTable, subscriptionTable, subscriptionTargetTable,
                        assetTable, domainTable, environmentTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants", "GET",
                new ListSubscriptionGrants(subscriptionGrantTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}", "GET",
                new GetSubscriptionGrant(subscriptionGrantTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}", "DELETE",
                new DeleteSubscriptionGrant(subscriptionGrantTable, mapper));
        register("/v2/domains/{domainIdentifier}/subscription-grants/{identifier}/status/{assetIdentifier}", "PATCH",
                new UpdateSubscriptionGrantStatus(subscriptionGrantTable, mapper));
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent request, Context context) {
        String resourcePath = request.getResource();
        String httpMethod = request.getHttpMethod();
        Map<String, RouteHandler> methodMap = handlers.get(resourcePath);

        if (methodMap != null) {
            RouteHandler handler = methodMap.get(httpMethod);
            if (handler != null) {
                return handler.handle(request);
            }
            return ResponseUtils.error(405, "MethodNotAllowedException", "Method Not Allowed: " + httpMethod, objectMapper);
        }
        return ResponseUtils.notFoundError("Resource Not Found: " + resourcePath, objectMapper);
    }
}
