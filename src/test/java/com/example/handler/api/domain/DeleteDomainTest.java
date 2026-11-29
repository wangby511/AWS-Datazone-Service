package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.pagination.sync.SdkIterable;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeleteDomainTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbIndex<Project> mockProjectIndex;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private DeleteDomain handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";

    @BeforeEach
    void setUp() {
        handler = new DeleteDomain(mockDomainTable, mockProjectTable, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSuccessfulDeletionWhenNoProjectsExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Project>emptyList())).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        assertTrue(response.getBody().contains("DELETING"));
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenProjectsExist() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        Project child = Project.builder().id("proj-1").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(child))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testCascadeDeleteRemovesProjectsAndDomain() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        Project child1 = Project.builder().id("proj-1").domainId(VALID_DOMAIN_ID).build();
        Project child2 = Project.builder().id("proj-2").domainId(VALID_DOMAIN_ID).build();
        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(child1, child2))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("cascadeDelete", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockProjectTable, times(2)).deleteItem(any(Key.class));
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testSkipDeletionCheckBypassesProjectQuery() {
        Domain existing = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(existing);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockProjectTable, never()).index(anyString());
        verify(mockDomainTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testBothSkipAndCascadeReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true", "cascadeDelete", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testDeleteNotFoundReturns404() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        verify(mockDomainTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testInvalidIdentifierReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "bad-id"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid identifier format."));
    }

    @Test
    void testMissingIdentifierReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(null);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing identifier."));
    }
}
