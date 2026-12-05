package com.example.handler.api.identity;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.handler.api.userprofile.CreateUserProfile;
import com.example.handler.api.userprofile.GetUserProfile;
import com.example.handler.api.userprofile.SearchUserProfiles;
import com.example.handler.api.userprofile.UpdateUserProfile;
import com.example.model.Domain;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.StatusEnums.UserProfileType;
import com.example.model.UserProfile;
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

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdentityAndGovernanceHandlersTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbIndex<UserProfile> mockUserKeyIndex;
    @Mock
    private DynamoDbIndex<UserProfile> mockUserDomainIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";

    @Test
    @SuppressWarnings("unchecked")
    void testUserProfileCreateGetUpdateSearchLifecycle() {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockUserProfileTable.index(Constants.GSI_BY_USER_KEY)).thenReturn(mockUserKeyIndex);

        SdkIterable<Page<UserProfile>> emptyKeyPages = mock(SdkIterable.class);
        when(mockUserKeyIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyKeyPages);
        when(emptyKeyPages.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<UserProfile>emptyList())).iterator());

        CreateUserProfile create = new CreateUserProfile(mockUserProfileTable, mockDomainTable, mapper);
        String iamArn = "arn:aws:iam::123456789012:role/AnalystRole";
        APIGatewayProxyResponseEvent createResp = create.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"userIdentifier\":\"%s\",\"userType\":\"IAM_ROLE\"}", iamArn)));

        assertEquals(201, createResp.getStatusCode());
        ArgumentCaptor<UserProfile> cap = ArgumentCaptor.forClass(UserProfile.class);
        verify(mockUserProfileTable).putItem(cap.capture());
        UserProfile saved = cap.getValue();
        assertEquals(UserProfileType.IAM, saved.getType());
        assertEquals(UserProfileStatus.ASSIGNED, saved.getStatus());
        assertEquals(iamArn, saved.getDetails().getIam().getArn());

        // GetUserProfile by raw IAM ARN via GSI by-user-key
        SdkIterable<Page<UserProfile>> foundPages = mock(SdkIterable.class);
        when(mockUserKeyIndex.query(any(QueryEnhancedRequest.class))).thenReturn(foundPages);
        when(foundPages.iterator()).thenReturn(
                Collections.singletonList(Page.create(List.of(saved))).iterator(),
                Collections.singletonList(Page.create(List.of(saved))).iterator());

        GetUserProfile get = new GetUserProfile(mockUserProfileTable, mapper);
        assertEquals(200, get.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "userIdentifier", iamArn))).getStatusCode());

        // UpdateUserProfile status -> ACTIVATED
        UpdateUserProfile update = new UpdateUserProfile(mockUserProfileTable, mockDomainTable, mapper);
        APIGatewayProxyResponseEvent updResp = update.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "userIdentifier", iamArn))
                .withBody("{\"status\":\"ACTIVATED\"}"));
        assertEquals(200, updResp.getStatusCode());
        assertEquals(UserProfileStatus.ACTIVATED, saved.getStatus());

        // SearchUserProfiles
        when(mockUserProfileTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockUserDomainIndex);
        SdkIterable<Page<UserProfile>> domainPages = mock(SdkIterable.class);
        when(mockUserDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(domainPages);
        when(domainPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(saved))).iterator());

        SearchUserProfiles search = new SearchUserProfiles(mockUserProfileTable, mockDomainTable, mapper);
        APIGatewayProxyResponseEvent searchResp = search.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"userType\":\"IAM_ROLE\",\"searchText\":\"Analyst\"}"));
        assertEquals(200, searchResp.getStatusCode());
        assertTrue(searchResp.getBody().contains(iamArn));
    }
}
