package com.example.dto;

import com.example.model.Asset;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchListingsResponse {
    private List<SearchListingsResultItem> items;
    private String nextToken;
    private Integer totalMatchCount;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SearchListingsResultItem {
        private AssetListingItem assetListing;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssetListingItem {
        private String listingId;
        private String listingRevision;
        private String name;
        private String description;
        private String entityId;
        private String entityRevision;
        private String entityType;
        private String owningProjectId;
        private String createdAt;
        private String listingCreatedBy;
    }

    public static SearchListingsResultItem fromAsset(Asset asset) {
        String listingId = asset.getListing() != null ? asset.getListing().getListingId() : asset.getListingId();
        String listingRev = asset.getListing() != null ? asset.getListing().getListingRevision() : "1";
        return SearchListingsResultItem.builder()
                .assetListing(AssetListingItem.builder()
                        .listingId(listingId)
                        .listingRevision(listingRev)
                        .name(asset.getName())
                        .description(asset.getDescription())
                        .entityId(asset.getId())
                        .entityRevision(asset.getRevision())
                        .entityType(asset.getTypeIdentifier())
                        .owningProjectId(asset.getOwningProjectId())
                        .createdAt(asset.getCreatedAt())
                        .listingCreatedBy(asset.getCreatedBy())
                        .build())
                .build();
    }
}
