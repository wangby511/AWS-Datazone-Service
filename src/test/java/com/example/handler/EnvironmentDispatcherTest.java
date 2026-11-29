package com.example.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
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

    @Test
    void testDynamoDbBeanTableSchemas() {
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
        assertEquals("domainId", envSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
        assertEquals("projectId", envSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROJECT));
        assertEquals("environmentProfileId", envSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_PROFILE));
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
    void testDispatcherRoutesV2DomainProfileAndEnvironmentPaths() {
        String domainId = "dzd-123456789012345678901234567890123456";
        String profileId = "prof-123";
        String envId = "env-123";

        Domain domain = Domain.builder().id(domainId).name("Sales").status(DomainStatus.AVAILABLE).build();
        EnvironmentProfile profile = EnvironmentProfile.builder().id(profileId).domainId(domainId).name("GlueProfile").build();
        Environment env = Environment.builder().id(envId).domainId(domainId).name("DevEnv").build();

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(domain);
        when(mockEnvProfileTable.getItem(any(Key.class))).thenReturn(profile);
        when(mockEnvironmentTable.getItem(any(Key.class))).thenReturn(env);

        EnvironmentDispatcher dispatcher = new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
                EnvironmentDispatcher.createDefaultObjectMapper());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId)), null).getStatusCode());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}/environment-profiles/{identifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId, "identifier", profileId)), null).getStatusCode());

        assertEquals(200, dispatcher.handleRequest(new APIGatewayProxyRequestEvent()
                .withResource("/v2/domains/{domainIdentifier}/environments/{identifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId, "identifier", envId)), null).getStatusCode());
    }

    @Test
    void testUnknownRouteAndMethodReturnJsonErrors() {
        EnvironmentDispatcher dispatcher = new EnvironmentDispatcher(
                mockDomainTable, mockProjectTable, mockEnvProfileTable, mockEnvironmentTable,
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
