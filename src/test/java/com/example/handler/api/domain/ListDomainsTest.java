package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.example.utils.PaginationUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.ScanEnhancedRequest;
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
class ListDomainsTest {

    @Mock
    private DynamoDbTable<Domain> mockTable;
    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private ListDomains handler;

    @BeforeEach
    void setUp() {
        handler = new ListDomains(mockTable, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSuccessfulList() {
        PageIterable<Domain> mockPageIterable = mock(PageIterable.class);
        Iterator<Page<Domain>> mockIterator = mock(Iterator.class);
        Page<Domain> mockPage = Page.create(Collections.singletonList(new Domain()));

        when(mockTable.scan(any(ScanEnhancedRequest.class))).thenReturn(mockPageIterable);
        when(mockPageIterable.iterator()).thenReturn(mockIterator);
        when(mockIterator.hasNext()).thenReturn(true);
        when(mockIterator.next()).thenReturn(mockPage);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent();

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListWithParamsStatusFilterAndNextToken() {
        PageIterable<Domain> mockPageIterable = mock(PageIterable.class);
        Iterator<Page<Domain>> mockIterator = mock(Iterator.class);
        Page<Domain> mockPage = Page.create(Collections.emptyList());

        when(mockTable.scan(any(ScanEnhancedRequest.class))).thenReturn(mockPageIterable);
        when(mockPageIterable.iterator()).thenReturn(mockIterator);
        when(mockIterator.hasNext()).thenReturn(true);
        when(mockIterator.next()).thenReturn(mockPage);

        String token = PaginationUtils.encodeToken(Map.of(
                "id", AttributeValue.builder().s("dzd-last-id").build()
        ));

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withQueryStringParameters(Map.of("maxResults", "5", "status", "AVAILABLE", "nextToken", token));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());

        ArgumentCaptor<ScanEnhancedRequest> captor = ArgumentCaptor.forClass(ScanEnhancedRequest.class);
        verify(mockTable).scan(captor.capture());
        ScanEnhancedRequest captured = captor.getValue();
        assertEquals(5, captured.limit());
        assertNotNull(captured.filterExpression());
        assertNotNull(captured.exclusiveStartKey());
        assertEquals("dzd-last-id", captured.exclusiveStartKey().get("id").s());
    }

    @Test
    void testInvalidStatusFilterReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withQueryStringParameters(Map.of("status", "UNKNOWN_STATUS"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }

    @Test
    void testInvalidMaxResultsReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withQueryStringParameters(Map.of("maxResults", "100"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }

    @Test
    void testInvalidNextTokenReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withQueryStringParameters(Map.of("nextToken", "not-a-valid-token"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
    }
}
