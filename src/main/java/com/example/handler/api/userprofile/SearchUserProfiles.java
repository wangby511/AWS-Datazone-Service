package com.example.handler.api.userprofile;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.PaginatedResult;
import com.example.dto.SearchUserProfilesRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.StatusEnums.UserProfileType;
import com.example.model.StatusEnums.UserType;
import com.example.model.UserProfile;
import com.example.utils.PaginationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class SearchUserProfiles implements RouteHandler {

    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public SearchUserProfiles(
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this.userProfileTable = userProfileTable;
        this.domainTable = domainTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            SearchUserProfilesRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), SearchUserProfilesRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getUserType() == null || reqBody.getUserType().isBlank()) {
                return ResponseUtils.validationError("Missing userType.", mapper);
            }
            UserType searchUserType;
            try {
                searchUserType = UserType.valueOf(reqBody.getUserType());
            } catch (IllegalArgumentException e) {
                return ResponseUtils.validationError("Invalid userType: " + reqBody.getUserType(), mapper);
            }

            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            if (reqBody.getMaxResults() != null) {
                maxResults = reqBody.getMaxResults();
                if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                    return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                }
            }

            Map<String, AttributeValue> exclusiveStartKey = null;
            if (reqBody.getNextToken() != null && !reqBody.getNextToken().isBlank()) {
                try {
                    exclusiveStartKey = PaginationUtils.decodeToken(reqBody.getNextToken());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid nextToken format.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            QueryEnhancedRequest.Builder qBuilder = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainIdentifier).build()))
                    .limit(maxResults);
            if (exclusiveStartKey != null) {
                qBuilder.exclusiveStartKey(exclusiveStartKey);
            }

            UserProfileType targetProfileType = (searchUserType == UserType.SSO_USER)
                    ? UserProfileType.SSO
                    : UserProfileType.IAM;
            String needle = (reqBody.getSearchText() != null && !reqBody.getSearchText().isBlank())
                    ? reqBody.getSearchText().toLowerCase(Locale.ROOT)
                    : null;

            List<UserProfile> items = new ArrayList<>();
            String nextToken = null;
            var iter = userProfileTable.index(Constants.GSI_BY_DOMAIN).query(qBuilder.build()).iterator();
            if (iter.hasNext()) {
                Page<UserProfile> page = iter.next();
                for (UserProfile p : page.items()) {
                    if (p.getType() != targetProfileType) {
                        continue;
                    }
                    if (needle == null || matchesSearchText(p, needle)) {
                        items.add(p);
                    }
                }
                if (page.lastEvaluatedKey() != null && !page.lastEvaluatedKey().isEmpty()) {
                    nextToken = PaginationUtils.encodeToken(page.lastEvaluatedKey());
                }
            }

            return ResponseUtils.json(200, new PaginatedResult<>(items, nextToken), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error searching user profiles: " + e.getMessage(), mapper);
        }
    }

    private boolean matchesSearchText(UserProfile p, String needle) {
        if (p.getId() != null && p.getId().toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        if (p.getDetails() != null) {
            if (p.getDetails().getIam() != null && p.getDetails().getIam().getArn() != null
                    && p.getDetails().getIam().getArn().toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
            if (p.getDetails().getSso() != null && p.getDetails().getSso().getUsername() != null
                    && p.getDetails().getSso().getUsername().toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
