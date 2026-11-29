package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GetDomainTest {

    @Mock
    private DynamoDbTable<Domain> mockTable;
    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private GetDomain handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";

    @BeforeEach
    void setUp() {
        handler = new GetDomain(mockTable, objectMapper);
    }

    @Test
    void testSuccessfulRetrieval() throws Exception {
        Domain domain = Domain.builder()
                .id(VALID_DOMAIN_ID)
                .name("Test Domain")
                .build();

        when(mockTable.getItem(any(Key.class))).thenReturn(domain);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());
        Domain returned = objectMapper.readValue(response.getBody(), Domain.class);
        assertEquals(VALID_DOMAIN_ID, returned.getId());
    }

    @Test
    void testMissingIdentifierReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Collections.emptyMap());

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing identifier."));
    }

    @Test
    void testInvalidIdentifierFormatReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "invalid-format-id"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid identifier format."));
    }

    @Test
    void testDomainNotFoundReturns404() {
        when(mockTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        assertEquals("ResourceNotFoundException", response.getHeaders().get("x-amzn-ErrorType"));
        assertTrue(response.getBody().contains("Domain not found."));
    }
}
