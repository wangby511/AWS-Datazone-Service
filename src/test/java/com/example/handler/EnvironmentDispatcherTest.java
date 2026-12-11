package com.example.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent.ProxyRequestContext;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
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
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.PaginationUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbTable<ProjectMembership> mockProjectMembershipTable;
    @Mock
    private DynamoDbTable<DomainUnit> mockDomainUnitTable;
    @Mock
    private DynamoDbTable<FormType> mockFormTypeTable;
    @Mock
    private DynamoDbTable<AssetType> mockAssetTypeTable;
    @Mock
    private DynamoDbTable<Glossary> mockGlossaryTable;
    @Mock
    private DynamoDbTable<GlossaryTerm> mockGlossaryTermTable;
    @Mock
    private DynamoDbTable<DataProduct> mockDataProductTable;
    @Mock
    private DynamoDbTable<AssetFilter> mockAssetFilterTable;
    @Mock
    private DynamoDbTable<IdempotencyRecord> mockIdempotencyTable;
    @Mock
    private DynamoDbTable<Notification> mockNotificationTable;

    private EnvironmentDispatcher createDispatcher() {
        return new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                mockAssetTable, mockDataSourceTable, mockDataSourceRunTable,
                mockSubTargetTable, mockSubRequestTable, mockSubscriptionTable, mockSubGrantTable,
                mockUserProfileTable, mockProjectMembershipTable, mockDomainUnitTable,
                mockFormTypeTable, mockAssetTypeTable, mockGlossaryTable, mockGlossaryTermTable,
                mockDataProductTable, mockAssetFilterTable, mockIdempotencyTable, mockNotificationTable,
                com.example.utils.AsyncTaskPublisher.disabled(),
                com.example.utils.CallerContextUtils.AuthMode.HYBRID,
                EnvironmentDispatcher.createDefaultObjectMapper());
    }

    @Test
    void testDynamoDbBeanTableSchemasForAll22Tables() {
        TableSchema<Domain> domainSchema = TableSchema.fromBean(Domain.class);
        assertEquals("id", domainSchema.tableMetadata().primaryPartitionKey());

        TableSchema<Project> projectSchema = TableSchema.fromBean(Project.class);
        assertEquals("id", projectSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", projectSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("domainUnitId", projectSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN_UNIT));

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

        TableSchema<UserProfile> userSchema = TableSchema.fromBean(UserProfile.class);
        assertEquals("id", userSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", userSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("userKey", userSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_USER_KEY));

        TableSchema<ProjectMembership> memberSchema = TableSchema.fromBean(ProjectMembership.class);
        assertEquals("projectId", memberSchema.tableMetadata().primaryPartitionKey());
        assertEquals("memberKey", memberSchema.tableMetadata().primarySortKey().orElse(null));
        assertEquals("domainId", memberSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("memberKey", memberSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_MEMBER));

        TableSchema<DomainUnit> unitSchema = TableSchema.fromBean(DomainUnit.class);
        assertEquals("id", unitSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", unitSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("parentDomainUnitId", unitSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PARENT));

        TableSchema<FormType> formTypeSchema = TableSchema.fromBean(FormType.class);
        assertEquals("typeKey", formTypeSchema.tableMetadata().primaryPartitionKey());
        assertEquals("revisionKey", formTypeSchema.tableMetadata().primarySortKey().orElse(null));
        assertEquals("domainId", formTypeSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("owningProjectId", formTypeSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));

        TableSchema<AssetType> assetTypeSchema = TableSchema.fromBean(AssetType.class);
        assertEquals("typeKey", assetTypeSchema.tableMetadata().primaryPartitionKey());
        assertEquals("revisionKey", assetTypeSchema.tableMetadata().primarySortKey().orElse(null));
        assertEquals("domainId", assetTypeSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("owningProjectId", assetTypeSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));

        TableSchema<Glossary> glossarySchema = TableSchema.fromBean(Glossary.class);
        assertEquals("id", glossarySchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", glossarySchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("owningProjectId", glossarySchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));

        TableSchema<GlossaryTerm> termSchema = TableSchema.fromBean(GlossaryTerm.class);
        assertEquals("id", termSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", termSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("glossaryId", termSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_GLOSSARY));

        TableSchema<DataProduct> dpSchema = TableSchema.fromBean(DataProduct.class);
        assertEquals("id", dpSchema.tableMetadata().primaryPartitionKey());
        assertEquals("revisionKey", dpSchema.tableMetadata().primarySortKey().orElse(null));
        assertEquals("domainId", dpSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("owningProjectId", dpSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));
        assertEquals("listingId", dpSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_LISTING_ID));

        TableSchema<AssetFilter> filterSchema = TableSchema.fromBean(AssetFilter.class);
        assertEquals("id", filterSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainId", filterSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("assetId", filterSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_ASSET));

        TableSchema<IdempotencyRecord> idempotencySchema = TableSchema.fromBean(IdempotencyRecord.class);
        assertEquals("tokenKey", idempotencySchema.tableMetadata().primaryPartitionKey());

        TableSchema<Notification> notificationSchema = TableSchema.fromBean(Notification.class);
        assertEquals("id", notificationSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainIdentifier", notificationSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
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

        EnvironmentDispatcher dispatcher = createDispatcher();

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
        EnvironmentDispatcher dispatcher = createDispatcher();

        APIGatewayProxyResponseEvent notFound = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent().withResource("/v2/unknown").withHttpMethod("GET"), null);
        assertEquals(404, notFound.getStatusCode());
        assertEquals("application/json", notFound.getHeaders().get("Content-Type"));

        APIGatewayProxyResponseEvent methodNotAllowed = dispatcher.handleRequest(
                new APIGatewayProxyRequestEvent().withResource("/v2/domains").withHttpMethod("DELETE"), null);
        assertEquals(405, methodNotAllowed.getStatusCode());
        assertEquals("application/json", methodNotAllowed.getHeaders().get("Content-Type"));
    }

    @Test
    void testProxyIntegrationExtractsPathParamsAndMatchesAll97Routes() {
        String domainId = "dzd-123456789012345678901234567890123456";
        String projId = "proj-123";
        String profId = "prof-123";
        String envId = "env-123";
        String targetId = "st-123";
        String assetId = "asset-123";
        String listingId = "lst-123";
        String dsId = "ds-123";
        String runId = "run-123";
        String reqId = "sr-123";
        String subId = "sub-123";
        String grantId = "sg-123";
        String userId = "user-123";
        String unitId = "du-123";
        String formTypeId = "CustomFormType";
        String assetTypeId = "CustomAssetType";
        String glossaryId = "gl-123";
        String termId = "gt-123";
        String dpId = "dp-123";
        String filterId = "af-123";

        EnvironmentDispatcher dispatcher = createDispatcher();

        RouteRouter router = dispatcher.getRouter();
        assertEquals(97, router.getRegisteredRouteCount());

        // Verify every single one of the 97 routes resolves dynamically with exact HTTP method & path params
        record Case(String method, String path, Map<String, String> expectedParams) {}
        List<Case> allCases = List.of(
                // Domain (5)
                new Case("POST", "/v2/domains", Map.of()),
                new Case("GET", "/v2/domains", Map.of()),
                new Case("GET", "/v2/domains/" + domainId, Map.of("domainIdentifier", domainId)),
                new Case("PUT", "/v2/domains/" + domainId, Map.of("domainIdentifier", domainId)),
                new Case("DELETE", "/v2/domains/" + domainId, Map.of("domainIdentifier", domainId)),
                // Project (5)
                new Case("POST", "/v2/domains/" + domainId + "/projects", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/projects", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/projects/" + projId, Map.of("domainIdentifier", domainId, "identifier", projId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/projects/" + projId, Map.of("domainIdentifier", domainId, "identifier", projId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/projects/" + projId, Map.of("domainIdentifier", domainId, "identifier", projId)),
                // ProjectMembership (3)
                new Case("POST", "/v2/domains/" + domainId + "/projects/" + projId + "/createMembership", Map.of("domainIdentifier", domainId, "identifier", projId)),
                new Case("POST", "/v2/domains/" + domainId + "/projects/" + projId + "/deleteMembership", Map.of("domainIdentifier", domainId, "identifier", projId)),
                new Case("GET", "/v2/domains/" + domainId + "/projects/" + projId + "/memberships", Map.of("domainIdentifier", domainId, "identifier", projId)),
                // UserProfile (4)
                new Case("POST", "/v2/domains/" + domainId + "/user-profiles", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/user-profiles/" + userId, Map.of("domainIdentifier", domainId, "userIdentifier", userId)),
                new Case("PUT", "/v2/domains/" + domainId + "/user-profiles/" + userId, Map.of("domainIdentifier", domainId, "userIdentifier", userId)),
                new Case("POST", "/v2/domains/" + domainId + "/search-user-profiles", Map.of("domainIdentifier", domainId)),
                // DomainUnit & EntityOwner (8)
                new Case("POST", "/v2/domains/" + domainId + "/domain-units", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/domain-units", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/domain-units/" + unitId, Map.of("domainIdentifier", domainId, "identifier", unitId)),
                new Case("PUT", "/v2/domains/" + domainId + "/domain-units/" + unitId, Map.of("domainIdentifier", domainId, "identifier", unitId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/domain-units/" + unitId, Map.of("domainIdentifier", domainId, "identifier", unitId)),
                new Case("POST", "/v2/domains/" + domainId + "/entities/DOMAIN_UNIT/" + unitId + "/addOwner",
                        Map.of("domainIdentifier", domainId, "entityType", "DOMAIN_UNIT", "entityIdentifier", unitId)),
                new Case("POST", "/v2/domains/" + domainId + "/entities/DOMAIN_UNIT/" + unitId + "/removeOwner",
                        Map.of("domainIdentifier", domainId, "entityType", "DOMAIN_UNIT", "entityIdentifier", unitId)),
                new Case("GET", "/v2/domains/" + domainId + "/entities/DOMAIN_UNIT/" + unitId + "/owners",
                        Map.of("domainIdentifier", domainId, "entityType", "DOMAIN_UNIT", "entityIdentifier", unitId)),
                // EnvironmentProfile (5)
                new Case("POST", "/v2/domains/" + domainId + "/environment-profiles", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/environment-profiles", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/environment-profiles/" + profId, Map.of("domainIdentifier", domainId, "identifier", profId)),
                new Case("PUT", "/v2/domains/" + domainId + "/environment-profiles/" + profId, Map.of("domainIdentifier", domainId, "identifier", profId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/environment-profiles/" + profId, Map.of("domainIdentifier", domainId, "identifier", profId)),
                // Environment (5)
                new Case("POST", "/v2/domains/" + domainId + "/environments", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/environments", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/environments/" + envId, Map.of("domainIdentifier", domainId, "identifier", envId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/environments/" + envId, Map.of("domainIdentifier", domainId, "identifier", envId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/environments/" + envId, Map.of("domainIdentifier", domainId, "identifier", envId)),
                // SubscriptionTarget (5)
                new Case("POST", "/v2/domains/" + domainId + "/environments/" + envId + "/subscription-targets", Map.of("domainIdentifier", domainId, "identifier", envId)),
                new Case("GET", "/v2/domains/" + domainId + "/environments/" + envId + "/subscription-targets", Map.of("domainIdentifier", domainId, "identifier", envId)),
                new Case("GET", "/v2/domains/" + domainId + "/environments/" + envId + "/subscription-targets/" + targetId, Map.of("domainIdentifier", domainId, "identifier", envId, "targetIdentifier", targetId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/environments/" + envId + "/subscription-targets/" + targetId, Map.of("domainIdentifier", domainId, "identifier", envId, "targetIdentifier", targetId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/environments/" + envId + "/subscription-targets/" + targetId, Map.of("domainIdentifier", domainId, "identifier", envId, "targetIdentifier", targetId)),
                // Asset, Listing & Search (8)
                new Case("POST", "/v2/domains/" + domainId + "/assets", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/assets/" + assetId, Map.of("domainIdentifier", domainId, "identifier", assetId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/assets/" + assetId, Map.of("domainIdentifier", domainId, "identifier", assetId)),
                new Case("POST", "/v2/domains/" + domainId + "/assets/" + assetId + "/revisions", Map.of("domainIdentifier", domainId, "identifier", assetId)),
                new Case("POST", "/v2/domains/" + domainId + "/listings/change-set", Map.of("domainIdentifier", domainId)),
                new Case("POST", "/v2/domains/" + domainId + "/listings/search", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/listings/" + listingId, Map.of("domainIdentifier", domainId, "identifier", listingId)),
                new Case("POST", "/v2/domains/" + domainId + "/search", Map.of("domainIdentifier", domainId)),
                // DataSource & DataSourceRun (8)
                new Case("POST", "/v2/domains/" + domainId + "/data-sources", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/data-sources", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/data-sources/" + dsId, Map.of("domainIdentifier", domainId, "identifier", dsId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/data-sources/" + dsId, Map.of("domainIdentifier", domainId, "identifier", dsId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/data-sources/" + dsId, Map.of("domainIdentifier", domainId, "identifier", dsId)),
                new Case("POST", "/v2/domains/" + domainId + "/data-sources/" + dsId + "/runs", Map.of("domainIdentifier", domainId, "identifier", dsId)),
                new Case("GET", "/v2/domains/" + domainId + "/data-sources/" + dsId + "/runs", Map.of("domainIdentifier", domainId, "identifier", dsId)),
                new Case("GET", "/v2/domains/" + domainId + "/data-source-runs/" + runId, Map.of("domainIdentifier", domainId, "identifier", runId)),
                // SubscriptionRequest (7)
                new Case("POST", "/v2/domains/" + domainId + "/subscription-requests", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/subscription-requests", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/subscription-requests/" + reqId, Map.of("domainIdentifier", domainId, "identifier", reqId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/subscription-requests/" + reqId, Map.of("domainIdentifier", domainId, "identifier", reqId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/subscription-requests/" + reqId, Map.of("domainIdentifier", domainId, "identifier", reqId)),
                new Case("PUT", "/v2/domains/" + domainId + "/subscription-requests/" + reqId + "/accept", Map.of("domainIdentifier", domainId, "identifier", reqId)),
                new Case("PUT", "/v2/domains/" + domainId + "/subscription-requests/" + reqId + "/reject", Map.of("domainIdentifier", domainId, "identifier", reqId)),
                // Subscription (3)
                new Case("GET", "/v2/domains/" + domainId + "/subscriptions", Map.of("domainIdentifier", domainId)),
                new Case("PUT", "/v2/domains/" + domainId + "/subscriptions/" + subId + "/cancel", Map.of("domainIdentifier", domainId, "identifier", subId)),
                new Case("PUT", "/v2/domains/" + domainId + "/subscriptions/" + subId + "/revoke", Map.of("domainIdentifier", domainId, "identifier", subId)),
                // SubscriptionGrant (5)
                new Case("POST", "/v2/domains/" + domainId + "/subscription-grants", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/subscription-grants", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/subscription-grants/" + grantId, Map.of("domainIdentifier", domainId, "identifier", grantId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/subscription-grants/" + grantId, Map.of("domainIdentifier", domainId, "identifier", grantId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/subscription-grants/" + grantId + "/status/" + assetId,
                        Map.of("domainIdentifier", domainId, "identifier", grantId, "assetIdentifier", assetId)),
                // FormType, AssetType & SearchTypes (7)
                new Case("POST", "/v2/domains/" + domainId + "/form-types", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/form-types/" + formTypeId, Map.of("domainIdentifier", domainId, "formTypeIdentifier", formTypeId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/form-types/" + formTypeId, Map.of("domainIdentifier", domainId, "formTypeIdentifier", formTypeId)),
                new Case("POST", "/v2/domains/" + domainId + "/asset-types", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/asset-types/" + assetTypeId, Map.of("domainIdentifier", domainId, "identifier", assetTypeId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/asset-types/" + assetTypeId, Map.of("domainIdentifier", domainId, "identifier", assetTypeId)),
                new Case("POST", "/v2/domains/" + domainId + "/types-search", Map.of("domainIdentifier", domainId)),
                // Glossary & GlossaryTerm (8)
                new Case("POST", "/v2/domains/" + domainId + "/glossaries", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/glossaries/" + glossaryId, Map.of("domainIdentifier", domainId, "identifier", glossaryId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/glossaries/" + glossaryId, Map.of("domainIdentifier", domainId, "identifier", glossaryId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/glossaries/" + glossaryId, Map.of("domainIdentifier", domainId, "identifier", glossaryId)),
                new Case("POST", "/v2/domains/" + domainId + "/glossary-terms", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/glossary-terms/" + termId, Map.of("domainIdentifier", domainId, "identifier", termId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/glossary-terms/" + termId, Map.of("domainIdentifier", domainId, "identifier", termId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/glossary-terms/" + termId, Map.of("domainIdentifier", domainId, "identifier", termId)),
                // DataProduct (5)
                new Case("POST", "/v2/domains/" + domainId + "/data-products", Map.of("domainIdentifier", domainId)),
                new Case("GET", "/v2/domains/" + domainId + "/data-products/" + dpId, Map.of("domainIdentifier", domainId, "identifier", dpId)),
                new Case("POST", "/v2/domains/" + domainId + "/data-products/" + dpId + "/revisions", Map.of("domainIdentifier", domainId, "identifier", dpId)),
                new Case("GET", "/v2/domains/" + domainId + "/data-products/" + dpId + "/revisions", Map.of("domainIdentifier", domainId, "identifier", dpId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/data-products/" + dpId, Map.of("domainIdentifier", domainId, "identifier", dpId)),
                // AssetFilter (5)
                new Case("POST", "/v2/domains/" + domainId + "/assets/" + assetId + "/filters", Map.of("domainIdentifier", domainId, "assetIdentifier", assetId)),
                new Case("GET", "/v2/domains/" + domainId + "/assets/" + assetId + "/filters", Map.of("domainIdentifier", domainId, "assetIdentifier", assetId)),
                new Case("GET", "/v2/domains/" + domainId + "/assets/" + assetId + "/filters/" + filterId,
                        Map.of("domainIdentifier", domainId, "assetIdentifier", assetId, "identifier", filterId)),
                new Case("PATCH", "/v2/domains/" + domainId + "/assets/" + assetId + "/filters/" + filterId,
                        Map.of("domainIdentifier", domainId, "assetIdentifier", assetId, "identifier", filterId)),
                new Case("DELETE", "/v2/domains/" + domainId + "/assets/" + assetId + "/filters/" + filterId,
                        Map.of("domainIdentifier", domainId, "assetIdentifier", assetId, "identifier", filterId)),
                // Notification (1)
                new Case("GET", "/v2/domains/" + domainId + "/notifications", Map.of("domainIdentifier", domainId))
        );
        assertEquals(97, allCases.size());

        for (Case c : allCases) {
            RouteRouter.RouteMatch match = router.matchPath(c.path());
            assertNotNull(match, "Expected path to match: " + c.path());
            assertNotNull(match.getMethodHandlers().get(c.method()),
                    "Expected method " + c.method() + " on " + c.path());
            assertEquals(c.expectedParams(), match.getPathParameters(),
                    "Extracted path params mismatch for " + c.path());
        }
    }

    @Test
    void testProxyIntegrationEndToEndDispatchAndStaticPrecedence() {
        String domainId = "dzd-123456789012345678901234567890123456";
        String envId = "env-123";
        String targetId = "st-123";
        String grantId = "sg-123";

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(domainId).name("Sales").status(DomainStatus.AVAILABLE).build());
        when(mockSubTargetTable.getItem(any(Key.class)))
                .thenReturn(SubscriptionTarget.builder().id(targetId).domainId(domainId).environmentId(envId).build());
        when(mockSubGrantTable.getItem(any(Key.class)))
                .thenReturn(SubscriptionGrant.builder().id(grantId).domainId(domainId).build());

        EnvironmentDispatcher dispatcher = createDispatcher();

        // 1. Standard /v2/{proxy+} API Gateway event (GET deep nested SubscriptionTarget)
        APIGatewayProxyResponseEvent targetResp = dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/{proxy+}")
                .withPath("/v2/domains/" + domainId + "/environments/" + envId + "/subscription-targets/" + targetId)
                .withHttpMethod("GET")
                .withPathParameters(Map.of("proxy", "domains/" + domainId + "/environments/" + envId + "/subscription-targets/" + targetId)), null);
        assertEquals(200, targetResp.getStatusCode());

        // 2. Trailing slash & stage-prefixed path still resolve cleanly
        ProxyRequestContext ctx = new ProxyRequestContext();
        ctx.setStage("personal");
        APIGatewayProxyResponseEvent stagedResp = dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/{proxy+}")
                .withPath("/personal/v2/domains/" + domainId + "/")
                .withHttpMethod("GET")
                .withRequestContext(ctx), null);
        assertEquals(200, stagedResp.getStatusCode());

        // 3. Fallback when event.path is omitted (reconstructs from {proxy+} path param)
        APIGatewayProxyResponseEvent fallbackResp = dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/{proxy+}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("proxy", "domains/" + domainId + "/subscription-grants/" + grantId)), null);
        assertEquals(200, fallbackResp.getStatusCode());

        // 4. Static segment 'change-set' takes precedence over {identifier} -> GET returns 405 (NOT GetListing)
        APIGatewayProxyResponseEvent staticPrecedence405 = dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/{proxy+}")
                .withPath("/v2/domains/" + domainId + "/listings/change-set")
                .withHttpMethod("GET"), null);
        assertEquals(405, staticPrecedence405.getStatusCode());
        assertEquals("MethodNotAllowedException", staticPrecedence405.getHeaders().get("x-amzn-ErrorType"));

        // 5. Unknown proxy path -> 404; double slash -> 404; RFC 3986 path decoding preserves '+'
        APIGatewayProxyResponseEvent unknownProxy = dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/{proxy+}")
                .withPath("/v2/domains/" + domainId + "/nonexistent")
                .withHttpMethod("GET"), null);
        assertEquals(404, unknownProxy.getStatusCode());
        assertNull(dispatcher.getRouter().matchPath("/v2//domains"));
        assertEquals("a+b c", RouteRouter.decodePathSegment("a+b%20c"));
    }

    @Test
    void testSmithyGeneratedOpenApiSpecHasExactParityWithDispatcherRoutes() throws Exception {
        Path openApiPath = Path.of("target/smithy/openapi/openapi/DataZoneService.openapi.json");
        assertTrue(Files.exists(openApiPath),
                "Expected Smithy-generated OpenAPI spec at " + openApiPath.toAbsolutePath());

        ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();
        JsonNode root = mapper.readTree(Files.readString(openApiPath));

        // Verify Smithy @sigv4 generated API Gateway awsSigv4 securityScheme and top-level security requirement
        JsonNode sigV4Scheme = root.path("components").path("securitySchemes").path("aws.auth.sigv4");
        assertFalse(sigV4Scheme.isMissingNode(), "OpenAPI spec must define aws.auth.sigv4 securityScheme");
        assertEquals("awsSigv4", sigV4Scheme.path("x-amazon-apigateway-authtype").asText());
        assertTrue(root.path("security").isArray() && root.path("security").size() >= 1,
                "OpenAPI spec must enforce top-level aws.auth.sigv4 security");
        assertTrue(root.path("security").get(0).has("aws.auth.sigv4"),
                "Top-level security must require aws.auth.sigv4");

        JsonNode pathsNode = root.get("paths");
        assertNotNull(pathsNode, "OpenAPI spec must contain paths");

        Set<String> smithyRoutes = new TreeSet<>();
        Iterator<Map.Entry<String, JsonNode>> pathFields = pathsNode.fields();
        while (pathFields.hasNext()) {
            Map.Entry<String, JsonNode> pathEntry = pathFields.next();
            String uri = pathEntry.getKey();
            JsonNode methodsNode = pathEntry.getValue();

            // Every path must have an auto-generated unauthenticated CORS OPTIONS mock integration from Smithy @cors
            JsonNode optionsNode = methodsNode.get("options");
            assertNotNull(optionsNode, "Expected auto-generated CORS OPTIONS method on " + uri);
            assertEquals("mock", optionsNode.path("x-amazon-apigateway-integration").path("type").asText());
            assertTrue(optionsNode.path("security").isArray() && optionsNode.path("security").isEmpty(),
                    "CORS OPTIONS preflight must remain unauthenticated (security: []) on " + uri);

            Iterator<Map.Entry<String, JsonNode>> methodFields = methodsNode.fields();
            while (methodFields.hasNext()) {
                Map.Entry<String, JsonNode> methodEntry = methodFields.next();
                String method = methodEntry.getKey().toUpperCase();
                if ("OPTIONS".equals(method)) {
                    continue;
                }
                smithyRoutes.add(method + " " + uri);

                // Every API operation must carry Lambda aws_proxy integration with ${AppHandlerArn} placeholder
                JsonNode integration = methodEntry.getValue().path("x-amazon-apigateway-integration");
                assertEquals("aws_proxy", integration.path("type").asText(), "Expected aws_proxy on " + method + " " + uri);
                assertEquals("POST", integration.path("httpMethod").asText());
                assertTrue(integration.path("uri").path("Fn::Sub").asText().contains("${AppHandlerArn}"),
                        "Expected Fn::Sub Lambda ARN placeholder on " + method + " " + uri);
            }
        }

        EnvironmentDispatcher dispatcher = createDispatcher();

        Set<String> dispatcherRoutes = dispatcher.getRouter().getRegisteredRouteSignatures();
        assertEquals(dispatcherRoutes, smithyRoutes,
                "Smithy model operations and EnvironmentDispatcher registered routes must match 1-to-1");
    }
}
