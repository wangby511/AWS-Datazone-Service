package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.UserProfileStatus;
import com.example.model.StatusEnums.UserProfileType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

/**
 * AWS DataZone UserProfile 实体。
 * PK: id; GSIs: by-domain (domainId), by-user-key (userKey = domainId#userIdentifier)
 */
@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserProfile {

    private String id;
    private String domainId;
    private UserProfileType type;
    private UserProfileStatus status;
    private UserProfileDetails details;

    /**
     * 内部唯一键 (domainId + "#" + userIdentifier)，用于按原始 IAM ARN 或用户名查重/反查。
     */
    @JsonIgnore
    private String userKey;

    private String createdAt;
    private String updatedAt;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_USER_KEY)
    public String getUserKey() {
        return userKey;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserProfileDetails {
        private IamUserProfileDetails iam;
        private SsoUserProfileDetails sso;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class IamUserProfileDetails {
        private String arn;
        private String principalId;
        private String sessionName;
        private String groupProfileId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SsoUserProfileDetails {
        private String username;
        private String firstName;
        private String lastName;
    }
}
