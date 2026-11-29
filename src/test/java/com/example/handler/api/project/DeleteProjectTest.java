package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Project;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeleteProjectTest {

    @Mock
    private DynamoDbTable<Project> mockTable;
    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private DeleteProject handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String VALID_PROJECT_ID = "proj-1234567890123456789012345678901";

    @BeforeEach
    void setUp() {
        handler = new DeleteProject(mockTable, objectMapper);
    }

    @Test
    void testSuccessfulDeletionReturns202() {
        Project mockProject = Project.builder()
                .id(VALID_PROJECT_ID)
                .domainId(VALID_DOMAIN_ID)
                .build();

        when(mockTable.getItem(any(Key.class))).thenReturn(mockProject);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testProjectNotFoundReturns404() {
        when(mockTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        assertTrue(response.getBody().contains("Project not found in this domain."));
        verify(mockTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testDomainMismatchReturns404() {
        Project mockProject = Project.builder()
                .id(VALID_PROJECT_ID)
                .domainId("dzd-other")
                .build();

        when(mockTable.getItem(any(Key.class))).thenReturn(mockProject);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        assertTrue(response.getBody().contains("Project not found in this domain."));
        verify(mockTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testInvalidIdFormatReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", "bad@id!"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid project identifier format."));
    }

    @Test
    void testInvalidSkipDeletionCheckReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "yes"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        verify(mockTable, never()).deleteItem(any(Key.class));
    }
}
