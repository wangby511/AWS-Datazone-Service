package com.example.handler;

import com.example.handler.api.RouteHandler;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Trie-based RESTful route matcher supporting both exact API Gateway template lookups
 * and dynamic path matching for API Gateway {proxy+} integrations.
 *
 * Static path segments always take precedence over parameterized segments ({paramName}),
 * matching AWS API Gateway's own route resolution semantics.
 */
public class RouteRouter {

    private final Map<String, Map<String, RouteHandler>> exactTemplateHandlers = new HashMap<>();
    private final RouteNode root = new RouteNode();

    public void register(String template, String method, RouteHandler handler) {
        if (template == null || template.isBlank() || method == null || method.isBlank() || handler == null) {
            throw new IllegalArgumentException("Route template, HTTP method, and handler must be non-null/non-blank.");
        }
        exactTemplateHandlers
                .computeIfAbsent(template, k -> new HashMap<>())
                .put(method, handler);

        String[] segments = splitNormalized(template);
        RouteNode curr = root;
        for (String seg : segments) {
            if (seg.startsWith("{") && seg.endsWith("}") && seg.length() > 2) {
                String paramName = seg.substring(1, seg.length() - 1);
                curr = curr.paramChildren.computeIfAbsent(paramName, k -> new RouteNode());
            } else {
                curr = curr.staticChildren.computeIfAbsent(seg, k -> new RouteNode());
            }
        }
        curr.methodHandlers.put(method, handler);
    }

    /**
     * Exact lookup by API Gateway resource template (e.g. "/v2/domains/{domainIdentifier}").
     * Preserves 100% backward compatibility with explicit API Gateway routes and existing tests.
     */
    public Map<String, RouteHandler> getExactTemplateHandlers(String resourceTemplate) {
        if (resourceTemplate == null) {
            return null;
        }
        return exactTemplateHandlers.get(resourceTemplate);
    }

    /**
     * Dynamically matches a concrete HTTP request path (e.g. "/v2/domains/dzd-123/listings/change-set")
     * against the registered route trie and extracts all path parameters.
     */
    public RouteMatch matchPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        String[] segments = splitNormalized(rawPath);
        if (segments.length == 0) {
            return null;
        }
        Map<String, String> captured = new HashMap<>();
        return dfsMatch(root, segments, 0, captured);
    }

    public int getRegisteredRouteCount() {
        return exactTemplateHandlers.values().stream().mapToInt(Map::size).sum();
    }

    java.util.Set<String> getRegisteredRouteSignatures() {
        java.util.Set<String> signatures = new java.util.TreeSet<>();
        for (Map.Entry<String, Map<String, RouteHandler>> pathEntry : exactTemplateHandlers.entrySet()) {
            for (String method : pathEntry.getValue().keySet()) {
                signatures.add(method + " " + pathEntry.getKey());
            }
        }
        return signatures;
    }

    private RouteMatch dfsMatch(RouteNode node, String[] segments, int index, Map<String, String> captured) {
        if (index == segments.length) {
            if (!node.methodHandlers.isEmpty()) {
                return new RouteMatch(
                        Collections.unmodifiableMap(node.methodHandlers),
                        Collections.unmodifiableMap(new HashMap<>(captured)));
            }
            return null;
        }

        String seg = segments[index];

        // 1. Static segment always takes priority over path parameter
        RouteNode staticChild = node.staticChildren.get(seg);
        if (staticChild != null) {
            RouteMatch match = dfsMatch(staticChild, segments, index + 1, captured);
            if (match != null) {
                return match;
            }
        }

        // 2. Parameterized segment fallback (never matches empty interior segments like "/v2//domains")
        if (!seg.isEmpty() && !node.paramChildren.isEmpty()) {
            String decoded = decodePathSegment(seg);
            for (Map.Entry<String, RouteNode> entry : node.paramChildren.entrySet()) {
                String paramName = entry.getKey();
                String previous = captured.put(paramName, decoded);
                RouteMatch match = dfsMatch(entry.getValue(), segments, index + 1, captured);
                if (match != null) {
                    return match;
                }
                if (previous == null) {
                    captured.remove(paramName);
                } else {
                    captured.put(paramName, previous);
                }
            }
        }

        return null;
    }

    private static String[] splitNormalized(String path) {
        String normalized = path;
        int queryIdx = normalized.indexOf('?');
        if (queryIdx >= 0) {
            normalized = normalized.substring(0, queryIdx);
        }
        if (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.isEmpty()) {
            return new String[0];
        }
        return normalized.split("/", -1);
    }

    /**
     * Decodes percent-encoded octets in a URL path segment while preserving literal '+' characters
     * (RFC 3986 path semantics: '+' is literal in paths, unlike application/x-www-form-urlencoded).
     */
    static String decodePathSegment(String segment) {
        if (segment.indexOf('%') < 0) {
            return segment;
        }
        try {
            return URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return segment;
        }
    }

    private static final class RouteNode {
        final Map<String, RouteNode> staticChildren = new HashMap<>();
        final Map<String, RouteNode> paramChildren = new LinkedHashMap<>();
        final Map<String, RouteHandler> methodHandlers = new HashMap<>();
    }

    public static final class RouteMatch {
        private final Map<String, RouteHandler> methodHandlers;
        private final Map<String, String> pathParameters;

        public RouteMatch(Map<String, RouteHandler> methodHandlers, Map<String, String> pathParameters) {
            this.methodHandlers = methodHandlers;
            this.pathParameters = pathParameters;
        }

        public Map<String, RouteHandler> getMethodHandlers() {
            return methodHandlers;
        }

        public Map<String, String> getPathParameters() {
            return pathParameters;
        }
    }
}
