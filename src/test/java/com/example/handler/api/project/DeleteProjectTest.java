package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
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
class DeleteProjectTest {

    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvironmentTable;
    @Mock
    private DynamoDbIndex<Environment> mockEnvironmentIndex;
    @Mock
    private DynamoDbTable<EnvironmentProfile> mockEnvProfileTable;
    @Mock
    private DynamoDbIndex<EnvironmentProfile> mockEnvProfileIndex;

    private ObjectMapper objectMapper = EnvironmentDispatcher.createDefaultObjectMapper();
    private DeleteProject handler;

    private static final String VALID_DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String VALID_PROJECT_ID = "proj-1234567890123456789012345678901";

    @BeforeEach
    void setUp() {
        handler = new DeleteProject(mockProjectTable, mockEnvironmentTable, mockEnvProfileTable, objectMapper);
    }

    @SuppressWarnings("unchecked")
    private <T> void stubEmptyByProject(DynamoDbTable<T> table, DynamoDbIndex<T> index) {
        when(table.index(Constants.GSI_BY_PROJECT)).thenReturn(index);
        SdkIterable<Page<T>> mockPages = mock(SdkIterable.class);
        when(index.query(any(QueryEnhancedRequest.class))).thenReturn(mockPages);
        when(mockPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<T>emptyList())).iterator());
    }

    @Test
    void testSuccessfulDeletionReturns202() {
        Project mockProject = Project.builder()
                .id(VALID_PROJECT_ID)
                .domainId(VALID_DOMAIN_ID)
                .build();

        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubEmptyByProject(mockEnvironmentTable, mockEnvironmentIndex);
        stubEmptyByProject(mockEnvProfileTable, mockEnvProfileIndex);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockProjectTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenEnvironmentsExist() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);

        Environment env = Environment.builder().id("env-1").projectId(VALID_PROJECT_ID).build();
        SdkIterable<Page<Environment>> envPages = mock(SdkIterable.class);
        when(mockEnvironmentTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockEnvironmentIndex);
        when(mockEnvironmentIndex.query(any(QueryEnhancedRequest.class))).thenReturn(envPages);
        when(envPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(env))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        assertEquals("ConflictException", response.getHeaders().get("x-amzn-ErrorType"));
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteBlockedWith409WhenEnvironmentProfilesExist() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);
        stubEmptyByProject(mockEnvironmentTable, mockEnvironmentIndex);

        EnvironmentProfile profile = EnvironmentProfile.builder().id("prof-1").projectId(VALID_PROJECT_ID).build();
        SdkIterable<Page<EnvironmentProfile>> profPages = mock(SdkIterable.class);
        when(mockEnvProfileTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockEnvProfileIndex);
        when(mockEnvProfileIndex.query(any(QueryEnhancedRequest.class))).thenReturn(profPages);
        when(profPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(profile))).iterator());

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(409, response.getStatusCode());
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testSkipDeletionCheckBypassesChildChecks() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId(VALID_DOMAIN_ID).build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID))
                .withQueryStringParameters(Map.of("skipDeletionCheck", "true"));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(202, response.getStatusCode());
        verify(mockEnvironmentTable, never()).index(anyString());
        verify(mockEnvProfileTable, never()).index(anyString());
        verify(mockProjectTable, times(1)).deleteItem(any(Key.class));
    }

    @Test
    void testProjectNotFoundReturns404() {
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(null);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        assertTrue(response.getBody().contains("Project not found in this domain."));
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }

    @Test
    void testDomainMismatchReturns404() {
        Project mockProject = Project.builder().id(VALID_PROJECT_ID).domainId("dzd-other").build();
        when(mockProjectTable.getItem(any(Key.class))).thenReturn(mockProject);

        APIGatewayProxyRequestEvent request = new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", VALID_DOMAIN_ID, "identifier", VALID_PROJECT_ID));

        APIGatewayProxyResponseEvent response = handler.handle(request);

        assertEquals(404, response.getStatusCode());
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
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
        verify(mockProjectTable, never()).deleteItem(any(Key.class));
    }
}
