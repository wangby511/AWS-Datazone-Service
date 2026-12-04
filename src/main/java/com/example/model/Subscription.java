package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Subscription {

    private String id;

    private String domainId;

    private String subscriptionRequestId;

    /**
     * Internal GSI keys for ListSubscriptions filters (owningProjectId = consumer, approverProjectId = producer).
     */
    private String subscribedListingId;

    private String owningProjectId;

    private String approverProjectId;

    private SubscriptionStatus status;

    private Boolean retainPermissions;

    private SubscribedListing subscribedListing;

    private SubscribedPrincipal subscribedPrincipal;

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

    @JsonIgnore
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_LISTING)
    public String getSubscribedListingId() {
        return subscribedListingId;
    }

    @JsonIgnore
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_OWNING_PROJECT)
    public String getOwningProjectId() {
        return owningProjectId;
    }

    @JsonIgnore
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_APPROVER_PROJECT)
    public String getApproverProjectId() {
        return approverProjectId;
    }
}
