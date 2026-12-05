package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.UserDesignation;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

/**
 * AWS DataZone ProjectMembership 实体。
 * 复合主键: projectId (PK) + memberKey (SK, USER#<userId> 或 GROUP#<groupId>)
 * GSIs: by-domain (domainId), by-member (memberKey)
 */
@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProjectMembership {

    private String projectId;

    @JsonIgnore
    private String memberKey;

    private String domainId;
    private MemberDetails memberDetails;
    private UserDesignation designation;
    private String createdAt;
    private String createdBy;

    @DynamoDbPartitionKey
    public String getProjectId() {
        return projectId;
    }

    @DynamoDbSortKey
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_MEMBER)
    public String getMemberKey() {
        return memberKey;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MemberDetails {
        private UserDetails user;
        private GroupDetails group;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserDetails {
        private String userId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GroupDetails {
        private String groupId;
    }
}
