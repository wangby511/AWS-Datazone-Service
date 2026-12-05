package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.example.constant.Constants;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.UserDesignation;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.UserProfile;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.List;
import java.util.Set;

/**
 * Multi-tenant RBAC helper resolving a caller's UserProfile and checking ProjectMembership designations.
 *
 * When no explicit caller identity is present ("SYSTEM"), authorization checks pass for backward compatibility.
 * When an explicit caller identity (x-datazone-user-id or IAM userArn) is supplied, the caller MUST hold
 * an active UserProfile and one of the required ProjectMembership designations on the target project.
 */
public class AuthorizationUtils {

    public static final Set<UserDesignation> OWNER_ONLY = Set.of(UserDesignation.PROJECT_OWNER);
    public static final Set<UserDesignation> OWNER_OR_CONTRIBUTOR = Set.of(
            UserDesignation.PROJECT_OWNER,
            UserDesignation.PROJECT_CONTRIBUTOR
    );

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
     * cannot access the domain or be assigned to projects.
     */
    public static boolean isProfileInactive(UserProfile profile) {
        return profile != null
                && (profile.getStatus() == UserProfileStatus.DEACTIVATED
                || profile.getStatus() == UserProfileStatus.NOT_ASSIGNED);
    }

    /**
     * Checks whether the request caller holds one of the {@code allowedDesignations} on {@code projectId}.
     * Returns {@code null} if authorized (or SYSTEM caller), or an error message string if denied (403).
     */
    public static String checkProjectPermission(
            APIGatewayProxyRequestEvent request,
            String domainId,
            String projectId,
            Set<UserDesignation> allowedDesignations,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> membershipTable) {
        if (CallerContextUtils.isSystemCaller(request) || membershipTable == null) {
            return null;
        }
        String caller = CallerContextUtils.resolveExplicitCaller(request);
        String resolvedUserId = caller;
        if (userProfileTable != null) {
            UserProfile profile = resolveUserProfile(userProfileTable, domainId, caller);
            if (profile != null) {
                if (isProfileInactive(profile)) {
                    return "Caller user profile is " + profile.getStatus() + ".";
                }
                resolvedUserId = profile.getId();
            }
        }

        String memberKey = IdUtils.buildMemberKey(resolvedUserId, null);
        ProjectMembership membership = membershipTable.getItem(Key.builder()
                .partitionValue(projectId)
                .sortValue(memberKey)
                .build());

        if (membership == null || !domainId.equals(membership.getDomainId())) {
            return "Access denied: caller '" + caller + "' is not a member of project '" + projectId + "'.";
        }
        if (membership.getDesignation() == null || !allowedDesignations.contains(membership.getDesignation())) {
            return "Access denied: caller '" + caller + "' with designation " + membership.getDesignation()
                    + " lacks required permission " + allowedDesignations + " on project '" + projectId + "'.";
        }
        return null;
    }

    /**
     * Counts how many PROJECT_OWNER members currently belong to {@code projectId}.
     */
    public static int countProjectOwners(DynamoDbTable<ProjectMembership> membershipTable, String projectId) {
        int owners = 0;
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(projectId).build()))
                .build();
        for (var page : membershipTable.query(req)) {
            for (ProjectMembership m : page.items()) {
                if (m.getDesignation() == UserDesignation.PROJECT_OWNER) {
                    owners++;
                }
            }
        }
        return owners;
    }

    /**
     * Returns true if the project currently has at least one PROJECT_OWNER member.
     */
    public static boolean hasAnyProjectOwner(DynamoDbTable<ProjectMembership> membershipTable, String projectId) {
        return countProjectOwners(membershipTable, projectId) > 0;
    }
}
