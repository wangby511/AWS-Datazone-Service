package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.example.constant.Constants;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves the authenticated calling principal from API Gateway IAM SigV4 {@code requestContext.identity.userArn}
 * (with STS assumed-role ARN normalization) or, in {@link AuthMode#HYBRID} dev/test mode, from the delegated
 * {@code x-datazone-user-id} header when no SigV4 identity is present.
 *
 * <p>Security invariant: A verified IAM SigV4 {@code requestContext.identity.userArn} ALWAYS takes precedence over
 * untrusted client headers ({@code x-datazone-user-id}) so authenticated callers cannot spoof other identities.</p>
 */
public class CallerContextUtils {

    private static final Pattern STS_ASSUMED_ROLE_PATTERN = Pattern.compile(Constants.STS_ASSUMED_ROLE_ARN_REGEX);
    private static final Pattern IAM_PRINCIPAL_PATTERN = Pattern.compile(Constants.IAM_PRINCIPAL_ARN_REGEX);

    public enum AuthSource {
        IAM_SIGV4,
        DELEGATED_HEADER,
        SYSTEM
    }

    public enum AuthMode {
        /**
         * Prefers verified API Gateway IAM SigV4 {@code userArn}; falls back to {@code x-datazone-user-id} header
         * or {@code SYSTEM} when invoked locally / in unit tests without SigV4 context.
         */
        HYBRID,
        /**
         * Production AWS mode: ONLY accepts verified API Gateway IAM SigV4 {@code requestContext.identity.userArn},
         * completely ignores {@code x-datazone-user-id}, and rejects unauthenticated requests with 403.
         */
        SIGV4_STRICT
    }

    public record CallerIdentity(
            String principalId,
            String rawArn,
            String canonicalRoleArn,
            String sessionName,
            String accountId,
            AuthSource authSource) {

        public boolean isSystem() {
            return authSource == AuthSource.SYSTEM;
        }

        public boolean isVerifiedSigV4() {
            return authSource == AuthSource.IAM_SIGV4;
        }

        /**
         * Returns the preferred stable owner/member identifier (canonical IAM Role ARN for STS assumed roles,
         * otherwise {@code principalId}).
         */
        public String stablePrincipalId() {
            return (canonicalRoleArn != null && !canonicalRoleArn.isBlank()) ? canonicalRoleArn : principalId;
        }

        /**
         * Returns ordered lookup candidates for matching registered {@code UserProfile} / {@code ProjectMembership}
         * / {@code DomainUnit} owner records: exact raw ARN / principal first, then normalized IAM Role ARN.
         */
        public List<String> lookupCandidates() {
            Set<String> candidates = new LinkedHashSet<>();
            if (rawArn != null && !rawArn.isBlank()) {
                candidates.add(rawArn);
            }
            if (canonicalRoleArn != null && !canonicalRoleArn.isBlank()) {
                candidates.add(canonicalRoleArn);
            }
            if (principalId != null && !principalId.isBlank()) {
                candidates.add(principalId);
            }
            return new ArrayList<>(candidates);
        }
    }

    private CallerContextUtils() {}

    public static AuthMode resolveConfiguredAuthMode() {
        return parseAuthMode(System.getenv(Constants.AUTH_MODE_ENV));
    }

    public static AuthMode parseAuthMode(String value) {
        if (value == null || value.isBlank()) {
            return AuthMode.HYBRID;
        }
        if (Constants.AUTH_MODE_SIGV4_STRICT.equalsIgnoreCase(value.trim())) {
            return AuthMode.SIGV4_STRICT;
        }
        return AuthMode.HYBRID;
    }

    public static CallerIdentity resolveCallerIdentity(APIGatewayProxyRequestEvent request) {
        return resolveCallerIdentity(request, resolveConfiguredAuthMode());
    }

    public static CallerIdentity resolveCallerIdentity(APIGatewayProxyRequestEvent request, AuthMode authMode) {
        if (request == null) {
            return systemIdentity();
        }

        // 1. Highest trust: verified API Gateway IAM SigV4 identity (cannot be spoofed by client headers)
        if (request.getRequestContext() != null && request.getRequestContext().getIdentity() != null) {
            var identity = request.getRequestContext().getIdentity();
            String userArn = identity.getUserArn();
            String accountId = (identity.getAccountId() != null && !identity.getAccountId().isBlank())
                    ? identity.getAccountId().trim()
                    : null;

            if (userArn != null && !userArn.isBlank()) {
                String trimmedArn = userArn.trim();
                String canonicalRoleArn = normalizeAssumedRoleArn(trimmedArn);
                String sessionName = extractSessionName(trimmedArn);
                String resolvedAccount = (accountId != null) ? accountId : extractAccountId(trimmedArn);
                return new CallerIdentity(trimmedArn, trimmedArn, canonicalRoleArn, sessionName, resolvedAccount, AuthSource.IAM_SIGV4);
            }

            if (authMode != AuthMode.SIGV4_STRICT) {
                String caller = identity.getCaller();
                if (caller != null && !caller.isBlank()) {
                    String trimmedCaller = caller.trim();
                    return new CallerIdentity(trimmedCaller, null, null, null, accountId, AuthSource.IAM_SIGV4);
                }
            }
        }

        // In SIGV4_STRICT mode, untrusted client headers are NEVER accepted
        if (authMode == AuthMode.SIGV4_STRICT) {
            return systemIdentity();
        }

        // 2. HYBRID dev/test fallback: delegated x-datazone-user-id header (only when no SigV4 identity is present)
        Map<String, String> headers = request.getHeaders();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null
                        && entry.getKey().equalsIgnoreCase(Constants.CALLER_USER_HEADER)
                        && entry.getValue() != null
                        && !entry.getValue().isBlank()) {
                    String headerVal = entry.getValue().trim();
                    String canonicalRoleArn = normalizeAssumedRoleArn(headerVal);
                    String sessionName = extractSessionName(headerVal);
                    String rawArn = headerVal.startsWith("arn:") ? headerVal : null;
                    String accountId = extractAccountId(headerVal);
                    return new CallerIdentity(headerVal, rawArn, canonicalRoleArn, sessionName, accountId, AuthSource.DELEGATED_HEADER);
                }
            }
        }

        return systemIdentity();
    }

    public static String resolveCallerId(APIGatewayProxyRequestEvent request) {
        return resolveCallerIdentity(request).principalId();
    }

    /**
     * Returns the explicit authenticated caller identity (verified IAM ARN or delegated UserProfile ID),
     * or {@code null} when no caller identity was supplied on the request.
     */
    public static String resolveExplicitCaller(APIGatewayProxyRequestEvent request) {
        CallerIdentity identity = resolveCallerIdentity(request);
        return identity.isSystem() ? null : identity.principalId();
    }

    public static boolean isSystemCaller(APIGatewayProxyRequestEvent request) {
        CallerIdentity identity = resolveCallerIdentity(request);
        return identity.isSystem() || Constants.DEFAULT_SYSTEM_CALLER.equals(identity.principalId());
    }

    /**
     * Normalizes an STS assumed-role ARN ({@code arn:aws:sts::<acct>:assumed-role/<roleName>/<sessionName>})
     * to its canonical IAM Role ARN ({@code arn:aws:iam::<acct>:role/<roleName>}).
     * Returns {@code null} if {@code arn} is not an STS assumed-role ARN.
     */
    public static String normalizeAssumedRoleArn(String arn) {
        if (arn == null || arn.isBlank()) {
            return null;
        }
        Matcher m = STS_ASSUMED_ROLE_PATTERN.matcher(arn.trim());
        if (!m.matches()) {
            return null;
        }
        String partition = m.group(1);
        String accountId = m.group(2);
        String roleName = m.group(3);
        return "arn:" + partition + ":iam::" + accountId + ":role/" + roleName;
    }

    /**
     * Extracts {@code <sessionName>} from an STS assumed-role ARN, or {@code null} otherwise.
     */
    public static String extractSessionName(String arn) {
        if (arn == null || arn.isBlank()) {
            return null;
        }
        Matcher m = STS_ASSUMED_ROLE_PATTERN.matcher(arn.trim());
        return m.matches() ? m.group(4) : null;
    }

    /**
     * Extracts the 12-digit AWS account ID from an IAM or STS ARN, or {@code null} otherwise.
     */
    public static String extractAccountId(String arn) {
        if (arn == null || arn.isBlank()) {
            return null;
        }
        Matcher sts = STS_ASSUMED_ROLE_PATTERN.matcher(arn.trim());
        if (sts.matches()) {
            return sts.group(2);
        }
        Matcher iam = IAM_PRINCIPAL_PATTERN.matcher(arn.trim());
        return iam.matches() ? iam.group(2) : null;
    }

    private static CallerIdentity systemIdentity() {
        return new CallerIdentity(Constants.DEFAULT_SYSTEM_CALLER, null, null, null, null, AuthSource.SYSTEM);
    }
}
