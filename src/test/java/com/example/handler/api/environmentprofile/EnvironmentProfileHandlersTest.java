package com.example.handler.api.environmentprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.Project;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.ProjectStatus;
import com.example.utils.PaginationUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EnvironmentProfileHandlersTest {

    @Mock
    private DynamoDbTable<EnvironmentProfile> mockProfileTable;
    @Mock
    private DynamoDbIndex<EnvironmentProfile> mockProfileDomainIndex;
    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbTable<Environment> mockEnvironmentTable;
    @Mock
    private DynamoDbIndex<Environment> mockEnvironmentProfileIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String PROFILE_ID = "prof-1234567890123456789012345678901";
    private static final String BLUEPRINT_ID = "bp-default-datalake-01";

    @Test
    @SuppressWarnings("unchecked")
    void testCreateEnvironmentProfileSuccess() {
        CreateEnvironmentProfile handler = new CreateEnvironmentProfile(mockProfileTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        when(mockProfileTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProfileDomainIndex);

        SdkIterable<Page<EnvironmentProfile>> emptyPages = mock(SdkIterable.class);
        when(mockProfileDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<EnvironmentProfile>emptyList())).iterator());

        String body = String.format(
                "{\"name\":\"DataLake Profile\",\"projectIdentifier\":\"%s\",\"environmentBlueprintIdentifier\":\"%s\",\"awsAccountId\":\"123456789012\",\"awsAccountRegion\":\"us-west-2\"}",
                PROJECT_ID, BLUEPRINT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(201, resp.getStatusCode());
        ArgumentCaptor<EnvironmentProfile> captor = ArgumentCaptor.forClass(EnvironmentProfile.class);
        verify(mockProfileTable).putItem(captor.capture());

        EnvironmentProfile saved = captor.getValue();
        assertEquals(DOMAIN_ID, saved.getDomainId());
        assertEquals(PROJECT_ID, saved.getProjectId());
        assertEquals(BLUEPRINT_ID, saved.getEnvironmentBlueprintId());
        assertEquals("123456789012", saved.getAwsAccountId());
        assertEquals("us-west-2", saved.getAwsAccountRegion());
        assertNotNull(saved.getId());
    }

    @Test
    void testCreateEnvironmentProfileProjectInWrongDomainReturns404() {
        CreateEnvironmentProfile handler = new CreateEnvironmentProfile(mockProfileTable, mockDomainTable, mockProjectTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(any(Key.class)))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId("dzd-other").projectStatus(ProjectStatus.ACTIVE).build());

        String body = String.format(
                "{\"name\":\"DataLake Profile\",\"projectIdentifier\":\"%s\",\"environmentBlueprintIdentifier\":\"%s\"}",
                PROJECT_ID, BLUEPRINT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(404, resp.getStatusCode());
        verify(mockProfileTable, never()).putItem(any(EnvironmentProfile.class));
    }

    @Test
    void testCreateEnvironmentProfileInvalidAwsRegionReturns400() {
        CreateEnvironmentProfile handler = new CreateEnvironmentProfile(mockProfileTable, mockDomainTable, mockProjectTable, mapper);

        String body = String.format(
                "{\"name\":\"DataLake Profile\",\"projectIdentifier\":\"%s\",\"environmentBlueprintIdentifier\":\"%s\",\"awsAccountRegion\":\"INVALID\"}",
                PROJECT_ID, BLUEPRINT_ID);

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(body));

        assertEquals(400, resp.getStatusCode());
        verify(mockProfileTable, never()).putItem(any(EnvironmentProfile.class));
    }

    @Test
    void testGetEnvironmentProfileSuccessAndDomainIsolation() {
        GetEnvironmentProfile handler = new GetEnvironmentProfile(mockProfileTable, mapper);
        EnvironmentProfile profile = EnvironmentProfile.builder().id(PROFILE_ID).domainId(DOMAIN_ID).name("P1").build();
        when(mockProfileTable.getItem(any(Key.class))).thenReturn(profile);

        assertEquals(200, handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", PROFILE_ID))).getStatusCode());

        assertEquals(404, handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", "dzd-other", "identifier", PROFILE_ID))).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testUpdateEnvironmentProfileSuccess() {
        UpdateEnvironmentProfile handler = new UpdateEnvironmentProfile(mockProfileTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProfileTable.getItem(any(Key.class)))
                .thenReturn(EnvironmentProfile.builder().id(PROFILE_ID).domainId(DOMAIN_ID).name("Old").build());
        when(mockProfileTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProfileDomainIndex);

        SdkIterable<Page<EnvironmentProfile>> emptyPages = mock(SdkIterable.class);
        when(mockProfileDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyPages);
        when(emptyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<EnvironmentProfile>emptyList())).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", PROFILE_ID))
                .withBody("{\"name\":\"Renamed\",\"description\":\"Updated desc\",\"awsAccountRegion\":\"eu-west-1\"}"));

        assertEquals(200, resp.getStatusCode());
        ArgumentCaptor<EnvironmentProfile> captor = ArgumentCaptor.forClass(EnvironmentProfile.class);
        verify(mockProfileTable).putItem(captor.capture());
        assertEquals("Renamed", captor.getValue().getName());
        assertEquals("eu-west-1", captor.getValue().getAwsAccountRegion());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testListEnvironmentProfilesWithFiltersAndToken() {
        ListEnvironmentProfiles handler = new ListEnvironmentProfiles(mockProfileTable, mockDomainTable, mapper);

        when(mockDomainTable.getItem(any(Key.class))).thenReturn(Domain.builder().id(DOMAIN_ID).build());
        when(mockProfileTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProfileDomainIndex);

        SdkIterable<Page<EnvironmentProfile>> pages = mock(SdkIterable.class);
        when(mockProfileDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(pages);
        when(pages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<EnvironmentProfile>emptyList())).iterator());

        String token = PaginationUtils.encodeToken(Map.of(
                "domainId", AttributeValue.builder().s(DOMAIN_ID).build(),
                "id", AttributeValue.builder().s(PROFILE_ID).build()
        ));

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withQueryStringParameters(Map.of("projectIdentifier", PROJECT_ID, "name", "Lake", "nextToken", token)));

        assertEquals(200, resp.getStatusCode());
        ArgumentCaptor<QueryEnhancedRequest> captor = ArgumentCaptor.forClass(QueryEnhancedRequest.class);
        verify(mockProfileDomainIndex).query(captor.capture());
        assertNotNull(captor.getValue().filterExpression());
        assertEquals(PROFILE_ID, captor.getValue().exclusiveStartKey().get("id").s());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteEnvironmentProfileBlockedWhenEnvironmentsExist() {
        DeleteEnvironmentProfile handler = new DeleteEnvironmentProfile(mockProfileTable, mockEnvironmentTable, mapper);

        when(mockProfileTable.getItem(any(Key.class)))
                .thenReturn(EnvironmentProfile.builder().id(PROFILE_ID).domainId(DOMAIN_ID).build());
        when(mockEnvironmentTable.index(Constants.GSI_BY_PROFILE)).thenReturn(mockEnvironmentProfileIndex);

        SdkIterable<Page<Environment>> envPages = mock(SdkIterable.class);
        when(mockEnvironmentProfileIndex.query(any(QueryEnhancedRequest.class))).thenReturn(envPages);
        when(envPages.iterator()).thenReturn(Collections.singletonList(
                Page.create(List.of(Environment.builder().id("env-1").environmentProfileId(PROFILE_ID).build()))).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", PROFILE_ID)));

        assertEquals(409, resp.getStatusCode());
        verify(mockProfileTable, never()).deleteItem(any(Key.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testDeleteEnvironmentProfileSuccessReturns204() {
        DeleteEnvironmentProfile handler = new DeleteEnvironmentProfile(mockProfileTable, mockEnvironmentTable, mapper);

        when(mockProfileTable.getItem(any(Key.class)))
                .thenReturn(EnvironmentProfile.builder().id(PROFILE_ID).domainId(DOMAIN_ID).build());
        when(mockEnvironmentTable.index(Constants.GSI_BY_PROFILE)).thenReturn(mockEnvironmentProfileIndex);

        SdkIterable<Page<Environment>> envPages = mock(SdkIterable.class);
        when(mockEnvironmentProfileIndex.query(any(QueryEnhancedRequest.class))).thenReturn(envPages);
        when(envPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Environment>emptyList())).iterator());

        APIGatewayProxyResponseEvent resp = handler.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", PROFILE_ID)));

        assertEquals(204, resp.getStatusCode());
        verify(mockProfileTable, times(1)).deleteItem(any(Key.class));
    }
}
