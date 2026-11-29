package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.model.Domain;
import com.example.model.StatusEnums.DomainStatus; // ⭐ 导入已更新
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreateDomainTest {

    @Mock
    private DynamoDbTable<Domain> mockTable;
    private ObjectMapper objectMapper = new ObjectMapper();
    private CreateDomain handler;
    
    private static final String VALID_ROLE_ARN = "arn:aws:iam::123456789012:role/DataZoneExecutionRole";

    @BeforeEach
    void setUp() {
        handler = new CreateDomain(mockTable, objectMapper);
    }

    @Test
    void testSuccessfulCreation() {
        String requestBody = "{\"name\": \"Finance Domain\", \"description\": \"Data for Finance team\", \"domainExecutionRole\": \""+VALID_ROLE_ARN+"\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(201, response.getStatusCode());
        
        ArgumentCaptor<Domain> captor = ArgumentCaptor.forClass(Domain.class);
        verify(mockTable).putItem(captor.capture());
        
        Domain savedDomain = captor.getValue();
        assertEquals("Finance Domain", savedDomain.getName());
        assertEquals(VALID_ROLE_ARN, savedDomain.getDomainExecutionRole());
        assertEquals(DomainStatus.CREATING, savedDomain.getStatus()); // ⭐ 检查状态
        assertNotNull(savedDomain.getIdentifier());
    }

    @Test
    void testMissingNameReturns400() {
        String requestBody = "{\"description\": \"Data for Finance team\", \"domainExecutionRole\": \""+VALID_ROLE_ARN+"\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertEquals("Missing domain name.", response.getBody());
        verify(mockTable, never()).putItem(any(Domain.class));
    }
    
    @Test
    void testMissingRoleReturns400() {
        String requestBody = "{\"name\": \"Finance Domain\", \"description\": \"Data for Finance team\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertEquals("Missing domainExecutionRole.", response.getBody());
        verify(mockTable, never()).putItem(any(Domain.class));
    }
    
    @Test
    void testInvalidRoleFormatReturns400() {
        String requestBody = "{\"name\": \"Finance Domain\", \"domainExecutionRole\": \"invalid-arn\"}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent().withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertEquals("Invalid domainExecutionRole format.", response.getBody());
        verify(mockTable, never()).putItem(any(Domain.class));
    }
}
