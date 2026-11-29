package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.example.model.StatusEnums.DomainStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UpdateDomainTest {

    @Mock
    private DynamoDbTable<Domain> mockTable;
    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private UpdateDomain handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String NEW_ROLE_ARN = "arn:aws:iam::123456789012:role/NewExecutionRole";

    @BeforeEach
    void setUp() {
        handler = new UpdateDomain(mockTable, objectMapper);
    }

    @Test
    void testSuccessfulUpdate() throws Exception {
        Domain existing = Domain.builder()
                .id(VALID_DOMAIN_ID)
                .name("Old Name")
                .description("Old Desc")
                .status(DomainStatus.AVAILABLE)
                .build();
        when(mockTable.getItem(any(Key.class))).thenReturn(existing);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"name\": \"New Name\", \"description\": \"New Desc\", \"domainExecutionRole\": \"" + NEW_ROLE_ARN + "\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());
        ArgumentCaptor<Domain> captor = ArgumentCaptor.forClass(Domain.class);
        verify(mockTable).putItem(captor.capture());

        Domain updated = captor.getValue();
        assertEquals("New Name", updated.getName());
        assertEquals("New Desc", updated.getDescription());
        assertEquals(NEW_ROLE_ARN, updated.getDomainExecutionRole());
        assertNotNull(updated.getLastUpdatedAt());
    }

    @Test
    void testUpdateDeletingDomainReturns409() {
        Domain existing = Domain.builder()
                .id(VALID_DOMAIN_ID)
                .status(DomainStatus.DELETING)
                .build();
        when(mockTable.getItem(any(Key.class))).thenReturn(existing);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"name\": \"New Name\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockTable, never()).putItem(any(Domain.class));
    }

    @Test
    void testUpdateNotFoundReturns404() {
        when(mockTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"name\": \"New Name\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        verify(mockTable, never()).putItem(any(Domain.class));
    }
}
