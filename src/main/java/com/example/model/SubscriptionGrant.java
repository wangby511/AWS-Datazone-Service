package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.SubscriptionGrantOverallStatus;
import com.example.model.StatusEnums.SubscriptionGrantStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

import java.util.List;

@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionGrant {

    private String id;

    private String domainId;

    private String subscriptionId;

    private String subscriptionTargetId;

    private String environmentId;

    private String subscribedListingId;

    private SubscriptionGrantOverallStatus status;

    private GrantedEntity grantedEntity;

    private List<SubscribedAsset> assets;

    private String createdAt;

    private String createdBy;

    private String updatedAt;

    private String updatedBy;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_SUBSCRIPTION)
    public String getSubscriptionId() {
        return subscriptionId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_TARGET)
    public String getSubscriptionTargetId() {
        return subscriptionTargetId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_ENVIRONMENT)
    public String getEnvironmentId() {
        return environmentId;
    }

    @JsonIgnore
    public String getSubscribedListingId() {
        return subscribedListingId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GrantedEntity {
        private ListingRevision listing;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ListingRevision {
        private String id;
        private String revision;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubscribedAsset {
        private String assetId;
        private String assetRevision;
        private SubscriptionGrantStatus status;
        private String targetName;
        private AssetScope assetScope;
        private String grantedTimestamp;
        private String failureTimestamp;
        private FailureCause failureCause;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssetScope {
        private String assetId;
        private List<String> filterIds;
        private String status;
        private String errorMessage;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FailureCause {
        private String message;
    }
}
