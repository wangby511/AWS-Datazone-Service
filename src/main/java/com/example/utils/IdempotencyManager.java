package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.model.IdempotencyRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Protocol-level {@code clientToken} idempotency engine aligned with AWS DataZone control-plane semantics:
 * <ul>
 *   <li>Validates {@code clientToken} format (non-blank string, max 128 chars) on mutating requests (POST/PUT/PATCH).</li>
 *   <li>Computes a canonical SHA-256 fingerprint of the JSON request body (object keys recursively sorted).</li>
 *   <li>Replays the exact cached 2xx status code and response body when the same caller retries with the same token and payload.</li>
 *   <li>Returns HTTP 409 {@code ConflictException} when a token is reused with a different request payload.</li>
 *   <li>Only caches 2xx responses (with 24h TTL) so failed 4xx/5xx requests can be corrected and retried.</li>
 * </ul>
 */
public class IdempotencyManager {

    private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH");

    private final DynamoDbTable<IdempotencyRecord> idempotencyTable;
    private final ObjectMapper canonicalMapper;

    public IdempotencyManager(DynamoDbTable<IdempotencyRecord> idempotencyTable) {
        this.idempotencyTable = idempotencyTable;
        this.canonicalMapper = new ObjectMapper();
        this.canonicalMapper.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public record TokenContext(String clientToken, String requestHash, String tokenKey) {}

    public record ExtractionResult(TokenContext context, APIGatewayProxyResponseEvent validationError) {}

    public record LookupResult(APIGatewayProxyResponseEvent response, boolean replay) {}

    public boolean isEnabled() {
        return idempotencyTable != null;
    }

    /**
     * Inspects a mutating request body for {@code clientToken}.
     * Returns {@code context == null && validationError == null} when the request does not carry a {@code clientToken}.
     */
    public ExtractionResult extractAndValidate(
            String callerId,
            String httpMethod,
            String normalizedPath,
            String rawBody,
            ObjectMapper mapper) {
        if (httpMethod == null || !MUTATING_METHODS.contains(httpMethod.toUpperCase())) {
            return new ExtractionResult(null, null);
        }
        if (rawBody == null || rawBody.isBlank()) {
            return new ExtractionResult(null, null);
        }

        JsonNode root;
        try {
            root = mapper.readTree(rawBody);
        } catch (Exception ignored) {
            // Let the downstream handler emit its standard JSON validation error
            return new ExtractionResult(null, null);
        }
        if (root == null || !root.isObject() || !root.has("clientToken") || root.get("clientToken").isNull()) {
            return new ExtractionResult(null, null);
        }

        JsonNode tokenNode = root.get("clientToken");
        if (!tokenNode.isTextual()) {
            return new ExtractionResult(null,
                    ResponseUtils.validationError("clientToken must be a string.", mapper));
        }
        String clientToken = tokenNode.asText();
        if (clientToken.isBlank() || clientToken.length() > Constants.CLIENT_TOKEN_MAX_LENGTH) {
            return new ExtractionResult(null,
                    ResponseUtils.validationError(
                            "clientToken must be between 1 and " + Constants.CLIENT_TOKEN_MAX_LENGTH + " characters.",
                            mapper));
        }

        String requestHash = computeCanonicalSha256(root);
        String tokenKey = buildTokenKey(callerId, httpMethod.toUpperCase(), normalizedPath, clientToken);
        return new ExtractionResult(new TokenContext(clientToken, requestHash, tokenKey), null);
    }

    /**
     * Checks DynamoDB for an unexpired idempotency record matching {@code ctx.tokenKey()}.
     * Returns {@code null} if unseen or expired; returns a replay 2xx response on payload match,
     * or 409 ConflictException on payload mismatch.
     */
    public LookupResult lookup(TokenContext ctx, ObjectMapper mapper) {
        if (idempotencyTable == null || ctx == null) {
            return null;
        }
        IdempotencyRecord existing = idempotencyTable.getItem(Key.builder().partitionValue(ctx.tokenKey()).build());
        if (existing == null) {
            return null;
        }
        long nowEpoch = Instant.now().getEpochSecond();
        if (existing.getExpiresAt() != null && existing.getExpiresAt() <= nowEpoch) {
            return null;
        }
        if (!ctx.requestHash().equals(existing.getRequestHash())) {
            return new LookupResult(
                    ResponseUtils.conflictError(
                            "Idempotency token '" + ctx.clientToken()
                                    + "' was already used with different request parameters.",
                            mapper),
                    false);
        }
        int status = (existing.getStatusCode() != null) ? existing.getStatusCode() : 200;
        Map<String, String> headers = new HashMap<>();
        if (status != 204) {
            headers.put("Content-Type", "application/json");
        }
        APIGatewayProxyResponseEvent replayResp = new APIGatewayProxyResponseEvent()
                .withStatusCode(status)
                .withHeaders(headers)
                .withBody(existing.getResponseBody() != null ? existing.getResponseBody() : "");
        return new LookupResult(replayResp, true);
    }

    /**
     * Persists successful 2xx responses with a 24-hour TTL for future idempotent retries.
     */
    public void recordSuccess(TokenContext ctx, APIGatewayProxyResponseEvent response) {
        if (idempotencyTable == null || ctx == null || response == null || response.getStatusCode() == null) {
            return;
        }
        int status = response.getStatusCode();
        if (status < 200 || status >= 300) {
            return;
        }
        Instant now = Instant.now();
        IdempotencyRecord record = IdempotencyRecord.builder()
                .tokenKey(ctx.tokenKey())
                .clientToken(ctx.clientToken())
                .requestHash(ctx.requestHash())
                .statusCode(status)
                .responseBody(response.getBody())
                .createdAt(now.toString())
                .expiresAt(now.getEpochSecond() + Constants.IDEMPOTENCY_TTL_SECONDS)
                .build();
        idempotencyTable.putItem(record);
    }

    static String buildTokenKey(String callerId, String httpMethod, String normalizedPath, String clientToken) {
        String safeCaller = (callerId != null && !callerId.isBlank()) ? callerId : Constants.DEFAULT_SYSTEM_CALLER;
        String safePath = (normalizedPath != null) ? normalizedPath : "";
        return safeCaller + "#" + httpMethod + "#" + safePath + "#" + clientToken;
    }

    String computeCanonicalSha256(JsonNode node) {
        try {
            Object normalized = normalizeNode(node);
            String canonicalJson = canonicalMapper.writeValueAsString(normalized);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute request fingerprint", e);
        }
    }

    private Object normalizeNode(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            var fields = node.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                sorted.put(entry.getKey(), normalizeNode(entry.getValue()));
            }
            return sorted;
        }
        if (node.isArray()) {
            java.util.List<Object> list = new java.util.ArrayList<>();
            for (JsonNode child : node) {
                list.add(normalizeNode(child));
            }
            return list;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isNumber()) {
            return node.numberValue();
        }
        return node.asText();
    }
}
