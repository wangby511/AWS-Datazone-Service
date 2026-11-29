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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreateDomainTest {

    @Mock
    private DynamoDbTable<Domain> mockTable;
    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private CreateDomain handler;

    private static final String VALID_ROLE_ARN = "arn:aws:iam::123456789012:role/DataZoneExecutionRole";

    @BeforeEach
    void setUp() {
        handler = new CreateDomain(mockTable, objectMapper);
    }

    @Test
    void testSuccessfulCreation() throws Exception {
        String requestBody = "{\"name\": \"Finance Domain\", \"description\": \"Data for Finance team\", \"domainExecutionRole\": \"" + VALID_ROLE_ARN + "\", \"tags\": {\"env\": \"dev\"}}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(201, response.getStatusCode());
        assertEquals("application/json", response.getHeaders().get("Content-Type"));

        ArgumentCaptor<Domain> captor = ArgumentCaptor.forClass(Domain.class);
        verify(mockTable).putItem(captor.capture());

        Domain savedDomain = captor.getValue();
        assertEquals("Finance Domain", savedDomain.getName());
        assertEquals(VALID_ROLE_ARN, savedDomain.getDomainExecutionRole());
        assertEquals(DomainStatus.AVAILABLE, savedDomain.getStatus());
        assertNotNull(savedDomain.getId());
        assertNotNull(savedDomain.getArn());
        assertNotNull(savedDomain.getRootDomainUnitId());
        assertNotNull(savedDomain.getPortalUrl());
        assertNotNull(savedDomain.getCreatedAt());
        assertEquals("V2", savedDomain.getDomainVersion());
        assertEquals("dev", savedDomain.getTags().get("env"));

        Domain returned = objectMapper.readValue(response.getBody(), Domain.class);
        assertEquals(savedDomain.getId(), returned.getId());
    }

    @Test
    void testMissingNameReturns400() {
        String requestBody = "{\"description\": \"Data for Finance team\", \"domainExecutionRole\": \"" + VALID_ROLE_ARN + "\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing domain name."));
        assertEquals("ValidationException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockTable, never()).putItem(any(Domain.class));
    }

    @Test
    void testMissingRoleReturns400() {
        String requestBody = "{\"name\": \"Finance Domain\", \"description\": \"Data for Finance team\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing domainExecutionRole."));
        verify(mockTable, never()).putItem(any(Domain.class));
    }

    @Test
    void testInvalidRoleFormatReturns400() {
        String requestBody = "{\"name\": \"Finance Domain\", \"domainExecutionRole\": \"invalid-arn\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid domainExecutionRole format."));
        verify(mockTable, never()).putItem(any(Domain.class));
    }

    @Test
    void testInvalidServiceRoleReturns400() {
        String requestBody = "{\"name\": \"Finance Domain\", \"domainExecutionRole\": \"" + VALID_ROLE_ARN + "\", \"serviceRole\": \"bad-role\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid serviceRole format."));
        verify(mockTable, never()).putItem(any(Domain.class));
    }

    @Test
    void testMalformedJsonReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody("{bad json");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        verify(mockTable, never()).putItem(any(Domain.class));
    }
}
