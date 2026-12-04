package com.example.model;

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
public class SubscribedListing {
    private String id;
    private String revision;
    private String name;
    private String description;
    private String ownerProjectId;
    private String ownerProjectName;
    private SubscribedListingItem item;

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubscribedListingItem {
        private SubscribedAssetListing assetListing;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubscribedAssetListing {
        private String entityId;
        private String entityRevision;
        private String entityType;
    }
}
