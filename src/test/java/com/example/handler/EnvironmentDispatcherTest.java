package com.example.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.utils.PaginationUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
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

    @Test
    void testDynamoDbBeanTableSchemas() {
        TableSchema<Domain> domainSchema = TableSchema.fromBean(Domain.class);
        assertEquals("identifier", domainSchema.tableMetadata().primaryPartitionKey());

        TableSchema<Project> projectSchema = TableSchema.fromBean(Project.class);
        assertEquals("id", projectSchema.tableMetadata().primaryPartitionKey());
        assertEquals("domainIdentifier", projectSchema.tableMetadata().indexPartitionKey(Constants.GSI_BY_DOMAIN));
    }

    @Test
    void testPaginationTokenRoundTrip() {
        Map<String, AttributeValue> key = Map.of(
                "domainIdentifier", AttributeValue.builder().s("dzd-abc").build(),
                "id", AttributeValue.builder().s("proj-123").build()
        );
        String encoded = PaginationUtils.encodeToken(key);
        assertNotNull(encoded);

        Map<String, AttributeValue> decoded = PaginationUtils.decodeToken(encoded);
        assertNotNull(decoded);
        assertEquals("dzd-abc", decoded.get("domainIdentifier").s());
        assertEquals("proj-123", decoded.get("id").s());
    }

    @Test
    void testDispatcherRoutesUnifiedDomainPath() {
        String domainId = "dzd-123456789012345678901234567890123456";
        Domain domain = Domain.builder().identifier(domainId).name("Sales").build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(domain);

        EnvironmentDispatcher dispatcher = new EnvironmentDispatcher(mockDomainTable, mockProjectTable, new ObjectMapper());
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withResource("/domains/{domainIdentifier}")
                .withHttpMethod("GET")
                .withPathParameters(Map.of("domainIdentifier", domainId));

        APIGatewayProxyResponseEvent response = dispatcher.handleRequest(request, null);
        assertEquals(200, response.getStatusCode());
    }
}
