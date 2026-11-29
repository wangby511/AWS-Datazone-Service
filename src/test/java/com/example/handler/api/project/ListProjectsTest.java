package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.model.Project;
import com.example.utils.PaginationUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.Iterator;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
    private ObjectMapper objectMapper = new ObjectMapper();
    private ListProjects handler;
    
    private static final String VALID_DOMAIN_ID = "dzd-123";

    @BeforeEach
    void setUp() {
        handler = new ListProjects(mockTable, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSuccessfulList() {
        PageIterable<Project> mockPageIterable = mock(PageIterable.class);
        Iterator<Page<Project>> mockIterator = mock(Iterator.class);
        Page<Project> mockPage = Page.create(Collections.emptyList());

        when(mockTable.index(any(String.class))).thenReturn(mockIndex);
        when(mockIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPageIterable);
        when(mockPageIterable.iterator()).thenReturn(mockIterator);
        when(mockIterator.hasNext()).thenReturn(true);
        when(mockIterator.next()).thenReturn(mockPage);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListWithNextToken() {
        PageIterable<Project> mockPageIterable = mock(PageIterable.class);
        Iterator<Page<Project>> mockIterator = mock(Iterator.class);
        Page<Project> mockPage = Page.create(Collections.emptyList());

        when(mockTable.index(any(String.class))).thenReturn(mockIndex);
        when(mockIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPageIterable);
        when(mockPageIterable.iterator()).thenReturn(mockIterator);
        when(mockIterator.hasNext()).thenReturn(true);
        when(mockIterator.next()).thenReturn(mockPage);

        String token = PaginationUtils.encodeToken(Map.of(
                "domainIdentifier", AttributeValue.builder().s(VALID_DOMAIN_ID).build(),
                "id", AttributeValue.builder().s("proj-last").build()
        ));

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("maxResults", "10", "nextToken", token));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());

        ArgumentCaptor<QueryEnhancedRequest> captor = ArgumentCaptor.forClass(QueryEnhancedRequest.class);
        verify(mockIndex).query(captor.capture());
        QueryEnhancedRequest captured = captor.getValue();
        assertNotNull(captured.exclusiveStartKey());
        assertEquals("proj-last", captured.exclusiveStartKey().get("id").s());
        assertEquals(VALID_DOMAIN_ID, captured.exclusiveStartKey().get("domainIdentifier").s());
    }

    @Test
    void testMissingDomainIdReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent();

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertEquals("Missing domainIdentifier.", response.getBody());
    }

    @Test
    void testInvalidMaxResultsReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("maxResults", "0"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }

    @Test
    void testMismatchedDomainNextTokenReturns400() {
        String token = PaginationUtils.encodeToken(Map.of(
                "domainIdentifier", AttributeValue.builder().s("dzd-other").build(),
                "id", AttributeValue.builder().s("proj-last").build()
        ));

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("nextToken", token));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }
}
