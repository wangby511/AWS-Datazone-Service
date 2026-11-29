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
class UpdateProjectTest {

    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbIndex<Project> mockProjectIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private UpdateProject handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String VALID_PROJECT_ID = "proj-1234567890123456789012345678901";

    @BeforeEach
    void setUp() {
        handler = new UpdateProject(mockProjectTable, mockDomainTable, objectMapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testSuccessfulUpdate() {
        Domain domain = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        Project existing = Project.builder()
                .id(VALID_PROJECT_ID)
                .domainId(VALID_DOMAIN_ID)
                .name("Old Project")
                .projectStatus(ProjectStatus.ACTIVE)
                .build();

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(domain);
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(existing);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Project>emptyList())).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID))
                .withBody("{\"name\": \"Renamed Project\", \"description\": \"Updated\", \"glossaryTerms\": [\"t1\"]}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(200, response.getStatusCode());
        ArgumentCaptor<Project> captor = ArgumentCaptor.forClass(Project.class);
        verify(mockProjectTable).putItem(captor.capture());

        Project saved = captor.getValue();
        assertEquals("Renamed Project", saved.getName());
        assertEquals("Updated", saved.getDescription());
        assertEquals(List.of("t1"), saved.getGlossaryTerms());
        assertNotNull(saved.getLastUpdatedAt());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDuplicateNameOnRenameReturns409() {
        Domain domain = Domain.builder().id(VALID_DOMAIN_ID).status(DomainStatus.AVAILABLE).build();
        Project existing = Project.builder()
                .id(VALID_PROJECT_ID)
                .domainId(VALID_DOMAIN_ID)
                .name("Old Project")
                .projectStatus(ProjectStatus.ACTIVE)
                .build();
        Project conflicting = Project.builder()
                .id("other-project-id")
                .domainId(VALID_DOMAIN_ID)
                .name("Taken Name")
                .build();

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(domain);
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(existing);
        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectIndex);

        SdkIterable<Page<Project>> mockPages = mock(SdkIterable.class);
        when(mockProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(conflicting))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID))
                .withBody("{\"name\": \"Taken Name\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }

    @Test
    void testUpdateProjectInMissingDomainReturns404() {
        when(mockDomainTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID))
                .withBody("{\"description\": \"Updated\"}");

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        verify(mockProjectTable, never()).putItem(any(Project.class));
    }
}
