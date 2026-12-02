package com.example.model;

import com.example.model.StatusEnums.ListingStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssetListingDetails {
    private String listingId;
    private String listingRevision;
    private ListingStatus listingStatus;

    /**
     * Persisted in DynamoDB for CreateListingChangeSet revision increments,
     * but omitted from GetAsset/CreateAsset JSON responses per AWS DataZone AssetListingDetails spec.
     */
    @JsonIgnore
    public String getListingRevision() {
        return listingRevision;
    }
}
