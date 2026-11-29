package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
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

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreateProjectTest {

    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbIndex<Project> mockProjectIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private CreateProject handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";

    @BeforeEach
    void setUp() {
        handler = new CreateProject(mockProjectTable, mockDomainTable, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSuccessfulCreation() {
        Domain parentDomain = Domain.builder()
                .id(VALID_DOMAIN_ID)
                .rootDomainUnitId("root-du-1")
                .status(DomainStatus.AVAILABLE)
                .build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(parentDomain);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Project>emptyList())).iterator());

        String requestBody = "{\"name\": \"Test Project\", \"description\": \"Project Desc\", \"glossaryTerms\": [\"term-1\"]}";
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody(requestBody);

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(201, response.getStatusCode());

        ArgumentCaptor<Project> captor = ArgumentCaptor.forClass(Project.class);
        verify(mockProjectTable).putItem(captor.capture());

        Project savedProject = captor.getValue();
        assertEquals(VALID_DOMAIN_ID, savedProject.getDomainId());
        assertEquals("root-du-1", savedProject.getDomainUnitId());
        assertEquals("Test Project", savedProject.getName());
        assertEquals(ProjectStatus.ACTIVE, savedProject.getProjectStatus());
        assertEquals(List.of("term-1"), savedProject.getGlossaryTerms());
        assertNotNull(savedProject.getId());
        assertNotNull(savedProject.getCreatedAt());
    }

    @Test
    void testDomainNotFoundReturns404() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"name\": \"Test Project\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        assertEquals("ResourceNotFoundException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }

    @Test
    void testDomainNotAvailableReturns409() {
        Domain creatingDomain = Domain.builder()
                .id(VALID_DOMAIN_ID)
                .status(DomainStatus.CREATING)
                .build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(creatingDomain);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"name\": \"Test Project\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDuplicateProjectNameInDomainReturns409() {
        Domain parentDomain = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(parentDomain);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        Project existing = Project.builder().id("proj-1").domainId(VALID_DOMAIN_ID).name("Test Project").build();
        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(existing))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"name\": \"Test Project\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }

    @Test
    void testMissingDomainIdReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withBody("{\"name\": \"Test Project\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing domainIdentifier."));
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }

    @Test
    void testInvalidDomainIdFormatReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "not-a-domain-id"))
                .withBody("{\"name\": \"Test Project\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Invalid domainIdentifier format."));
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }

    @Test
    void testMissingNameReturns400() {
        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID))
                .withBody("{\"description\": \"Only description\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("Missing project name."));
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }
}
