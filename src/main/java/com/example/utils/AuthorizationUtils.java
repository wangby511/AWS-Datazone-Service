package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.example.constant.Constants;
import com.example.model.DomainUnit;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.UserDesignation;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.UserProfile;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.ArrayList;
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
        var idx = userProfileTable.index(Constants.GSI_BY_USER_KEY);
        if (idx == null) {
            return null;
        }
        var pages = idx.query(req);
        if (pages == null) {
            return null;
        }
        var iter = pages.iterator();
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
     * cannot access the domain or be assigned to projects/domain units.
     */
    public static boolean isProfileInactive(UserProfile profile) {
        return profile != null
                && (profile.getStatus() == UserProfileStatus.DEACTIVATED
                || profile.getStatus() == UserProfileStatus.NOT_ASSIGNED);
    }

    /**
     * Domain-level caller status gate: blocks explicit non-SYSTEM callers whose {@link UserProfile}
     * in {@code domainId} is {@code DEACTIVATED} or {@code NOT_ASSIGNED} across all domain-scoped APIs
     * (both read and write). Returns {@code null} if allowed, or an error string if denied (403).
     */
    public static String checkActiveCallerProfile(
            APIGatewayProxyRequestEvent request,
            String domainId,
            DynamoDbTable<UserProfile> userProfileTable) {
        if (CallerContextUtils.isSystemCaller(request) || userProfileTable == null
                || domainId == null || domainId.isBlank()) {
            return null;
        }
        String caller = CallerContextUtils.resolveExplicitCaller(request);
        UserProfile profile = resolveUserProfile(userProfileTable, domainId, caller);
        if (isProfileInactive(profile)) {
            return "Access denied: caller user profile is " + profile.getStatus() + ".";
        }
        return null;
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
     * Checks cascading DomainUnit ownership: when a DomainUnit (or any of its ancestors) has owners
     * configured and the caller is non-SYSTEM, the caller MUST be an owner of {@code targetUnit}
     * or at least one ancestor DomainUnit. Returns {@code null} if authorized, or error string if denied (403).
     */
    public static String checkDomainUnitOwnerPermission(
            APIGatewayProxyRequestEvent request,
            String domainId,
            DomainUnit targetUnit,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<UserProfile> userProfileTable) {
        if (CallerContextUtils.isSystemCaller(request) || targetUnit == null) {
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

        List<DomainUnit> lineage = new ArrayList<>();
        lineage.add(targetUnit);
        if (domainUnitTable != null && targetUnit.getAncestorDomainUnitIds() != null) {
            for (String ancestorId : targetUnit.getAncestorDomainUnitIds()) {
                DomainUnit anc = domainUnitTable.getItem(Key.builder().partitionValue(ancestorId).build());
                if (anc != null && domainId.equals(anc.getDomainId())) {
                    lineage.add(anc);
                }
            }
        }

        boolean anyOwnerConfigured = false;
        for (DomainUnit unit : lineage) {
            if (unit.getOwners() != null && !unit.getOwners().isEmpty()) {
                anyOwnerConfigured = true;
                for (DomainUnitOwnerProperties owner : unit.getOwners()) {
                    if (owner.getUser() != null && owner.getUser().getUserId() != null) {
                        String ownerId = owner.getUser().getUserId();
                        if (ownerId.equals(resolvedUserId) || ownerId.equals(caller)) {
                            return null;
                        }
                    }
                }
            }
        }

        if (!anyOwnerConfigured) {
            return null;
        }
        return "Access denied: caller '" + caller + "' is not an owner of domain unit '"
                + targetUnit.getId() + "' or any of its ancestor domain units.";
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
