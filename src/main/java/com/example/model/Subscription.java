package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.SubscriptionGrant.AssetScope;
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

    /**
     * Approved AssetFilter scopes captured at AcceptSubscriptionRequest time and propagated to all grants
     * (both AUTOMATIC grants and subsequent manual CreateSubscriptionGrant calls).
     */
    private List<AssetScope> acceptedAssetScopes;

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

    @JsonIgnore
    public List<AssetScope> getAcceptedAssetScopes() {
        return acceptedAssetScopes;
    }
}
