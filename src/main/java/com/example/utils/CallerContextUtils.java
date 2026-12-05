package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.example.constant.Constants;

import java.util.Map;

/**
 * Resolves the calling principal identity from API Gateway request headers or IAM SigV4 requestContext.
 *
 * Resolution priority:
 * 1. Explicit header {@code x-datazone-user-id} (case-insensitive) — enables multi-tenant RBAC testing & delegated calls.
 * 2. API Gateway IAM SigV4 identity ({@code requestContext.identity.userArn} / {@code caller}).
 * 3. Fallback {@code "SYSTEM"} (unauthenticated / backward-compatible default).
 */
public class CallerContextUtils {

    private CallerContextUtils() {}

    public static String resolveCallerId(APIGatewayProxyRequestEvent request) {
        String explicit = resolveExplicitCaller(request);
        return (explicit != null) ? explicit : Constants.DEFAULT_SYSTEM_CALLER;
    }

    /**
     * Returns the explicit authenticated caller identity (UserProfile ID or IAM ARN),
     * or {@code null} when no caller identity was supplied on the request.
     */
    public static String resolveExplicitCaller(APIGatewayProxyRequestEvent request) {
        if (request == null) {
            return null;
        }
        Map<String, String> headers = request.getHeaders();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null
                        && entry.getKey().equalsIgnoreCase(Constants.CALLER_USER_HEADER)
                        && entry.getValue() != null
                        && !entry.getValue().isBlank()) {
                    return entry.getValue().trim();
                }
            }
        }
        if (request.getRequestContext() != null && request.getRequestContext().getIdentity() != null) {
            String userArn = request.getRequestContext().getIdentity().getUserArn();
            if (userArn != null && !userArn.isBlank()) {
                return userArn.trim();
            }
            String caller = request.getRequestContext().getIdentity().getCaller();
            if (caller != null && !caller.isBlank()) {
                return caller.trim();
            }
        }
        return null;
    }

    public static boolean isSystemCaller(APIGatewayProxyRequestEvent request) {
        String explicit = resolveExplicitCaller(request);
        return explicit == null || Constants.DEFAULT_SYSTEM_CALLER.equals(explicit);
    }
}
