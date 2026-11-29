package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.utils.PaginationUtils;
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
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.Iterator;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ListProjectsTest {

    @Mock
    private DynamoDbTable<Project> mockTable;
    @Mock
    private DynamoDbIndex<Project> mockIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private ListProjects handler;

    private static final String VALID_DOMAIN_ID = "dzd-123";

    @BeforeEach
    void setUp() {
        handler = new ListProjects(mockTable, mockDomainTable, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSuccessfulList() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(VALID_DOMAIN_ID).build());

        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        Iterator<Page<Project>> mockIterator = mock(Iterator.class);
        Page<Project> mockPage = Page.create(Collections.emptyList());

        when(mockTable.index(any(String.class))).thenReturn(mockIndex);
        when(mockIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(mockIterator);
        when(mockIterator.hasNext()).thenReturn(true);
        when(mockIterator.next()).thenReturn(mockPage);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListWithNameFilterAndNextToken() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(VALID_DOMAIN_ID).build());

        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        Iterator<Page<Project>> mockIterator = mock(Iterator.class);
        Page<Project> mockPage = Page.create(Collections.emptyList());

        when(mockTable.index(any(String.class))).thenReturn(mockIndex);
        when(mockIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(mockIterator);
        when(mockIterator.hasNext()).thenReturn(true);
        when(mockIterator.next()).thenReturn(mockPage);

        String token = PaginationUtils.encodeToken(Map.of(
                "domainId", AttributeValue.builder().s(VALID_DOMAIN_ID).build(),
                "id", AttributeValue.builder().s("proj-last").build()
        ));

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("maxResults", "10", "name", "Sales", "nextToken", token));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());

        ArgumentCaptor<QueryEnhancedRequest> captor = ArgumentCaptor.forClass(QueryEnhancedRequest.class);
        verify(mockIndex).query(captor.capture());
        QueryEnhancedRequest captured = captor.getValue();
        assertNotNull(captured.filterExpression());
        assertNotNull(captured.exclusiveStartKey());
        assertEquals("proj-last", captured.exclusiveStartKey().get("id").s());
        assertEquals(VALID_DOMAIN_ID, captured.exclusiveStartKey().get("domainId").s());
    }

    @Test
    void testDomainNotFoundReturns404() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
    }

    @Test
    void testMissingDomainIdReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent();

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing domainIdentifier."));
    }

    @Test
    void testInvalidMaxResultsReturns400() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(VALID_DOMAIN_ID).build());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("maxResults", "0"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }

    @Test
    void testMismatchedDomainNextTokenReturns400() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(VALID_DOMAIN_ID).build());

        String token = PaginationUtils.encodeToken(Map.of(
                "domainId", AttributeValue.builder().s("dzd-other").build(),
                "id", AttributeValue.builder().s("proj-last").build()
        ));

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("nextToken", token));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }
}
