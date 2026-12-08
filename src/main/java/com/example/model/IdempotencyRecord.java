package com.example.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;

/**
 * DynamoDB backing record for AWS DataZone {@code clientToken} idempotency.
 *
 * Partition key {@code tokenKey} scopes tokens by {@code callerId#HTTP_METHOD#normalizedPath#clientToken},
 * and {@code expiresAt} (Unix epoch seconds) drives automatic DynamoDB TTL cleanup after 24 hours.
 */
@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class IdempotencyRecord {

    private String tokenKey;

    private String clientToken;

    private String requestHash;

    private Integer statusCode;

    private String responseBody;

    private String createdAt;

    /**
     * DynamoDB TTL attribute in Unix epoch seconds (24 hours from creation).
     */
    private Long expiresAt;

    @DynamoDbPartitionKey
    public String getTokenKey() {
        return tokenKey;
    }
}
