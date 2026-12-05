package com.example.utils;

import com.example.constant.Constants;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.UserProfile;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.List;

/**
 * Identity resolution helper for domain-scoped UserProfiles.
 */
public class AuthorizationUtils {

    private AuthorizationUtils() {}

    /**
     * Resolves a UserProfile within a domain by either its generated {@code id} or raw {@code userIdentifier}
     * (IAM ARN / SSO username) via GSI {@code by-user-key}.
     */
    public static UserProfile resolveUserProfile(
            DynamoDbTable<UserProfile> userProfileTable,
            String domainId,
            String userIdentifier) {
        if (userProfileTable == null || domainId == null || userIdentifier == null || userIdentifier.isBlank()) {
            return null;
        }
        UserProfile byId = userProfileTable.getItem(Key.builder().partitionValue(userIdentifier).build());
        if (byId != null && domainId.equals(byId.getDomainId())) {
            return byId;
        }
        String userKey = IdUtils.buildUserKey(domainId, userIdentifier);
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(userKey).build()))
                .limit(1)
                .build();
        var iter = userProfileTable.index(Constants.GSI_BY_USER_KEY).query(req).iterator();
        if (iter.hasNext()) {
            List<UserProfile> items = iter.next().items();
            if (!items.isEmpty()) {
                return items.get(0);
            }
        }
        return null;
    }

    /**
     * Returns true if a UserProfile is inactive (DEACTIVATED or NOT_ASSIGNED) and therefore
     * cannot access the domain.
     */
    public static boolean isProfileInactive(UserProfile profile) {
        return profile != null
                && (profile.getStatus() == UserProfileStatus.DEACTIVATED
                || profile.getStatus() == UserProfileStatus.NOT_ASSIGNED);
    }
}
