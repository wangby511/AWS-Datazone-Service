package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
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
public class SubscriptionRequest {

    private String id;

    private String domainId;

    /**
     * Producer project owning the subscribed listing (used as approverProjectId GSI).
     */
    private String approverProjectId;

    /**
     * Consumer project requesting the subscription (used as requesterProjectId GSI).
     */
    private String requesterProjectId;

    /**
     * Primary subscribed listing ID for filtering.
     */
    private String primaryListingId;

    private SubscriptionRequestStatus status;

    private String requestReason;

    private String decisionComment;

    private String reviewerId;

    private String existingSubscriptionId;

    private List<SubscribedListing> subscribedListings;

    private List<SubscribedPrincipal> subscribedPrincipals;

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
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_APPROVER_PROJECT)
    public String getApproverProjectId() {
        return approverProjectId;
    }

    @JsonIgnore
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_REQUESTER_PROJECT)
    public String getRequesterProjectId() {
        return requesterProjectId;
    }

    @JsonIgnore
    public String getPrimaryListingId() {
        return primaryListingId;
    }
}
