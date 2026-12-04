package com.example.model;

import com.example.constant.Constants;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

import java.util.List;

@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Asset {

    private String id;

    /**
     * Internal DynamoDB sort key: "LATEST" for the active latest snapshot, or "REV#<n>" for immutable revisions.
     */
    private String revisionKey;

    private String revision;

    private String domainId;

    private String owningProjectId;

    private String externalIdentifier;

    /**
     * Internal sparse GSI partition key ("<domainId>#<externalIdentifier>") for deduplication within a Domain.
     */
    private String externalIdKey;

    private String name;

    private String description;

    private String typeIdentifier;

    private String typeRevision;

    private List<FormOutput> formsOutput;

    private List<FormOutput> readOnlyFormsOutput;

    private List<String> glossaryTerms;

    private AssetListingDetails listing;

    /**
     * Internal sparse GSI partition key for O(1) lookup by listingId (GetListing / CreateSubscriptionRequest).
     */
    private String listingId;

    private String createdAt;

    private String createdBy;

    private String firstRevisionCreatedAt;

    private String firstRevisionCreatedBy;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @JsonIgnore
    @DynamoDbSortKey
    @DynamoDbSecondarySortKey(indexNames = {
            Constants.GSI_BY_DOMAIN,
            Constants.GSI_BY_PROJECT,
            Constants.GSI_BY_EXTERNAL_ID,
            Constants.GSI_BY_LISTING_ID
    })
    public String getRevisionKey() {
        return revisionKey;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PROJECT)
    public String getOwningProjectId() {
        return owningProjectId;
    }

    @JsonIgnore
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_EXTERNAL_ID)
    public String getExternalIdKey() {
        return externalIdKey;
    }

    @JsonIgnore
    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_LISTING_ID)
    public String getListingId() {
        return listingId;
    }
}
