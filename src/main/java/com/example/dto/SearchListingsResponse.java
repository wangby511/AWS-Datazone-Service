package com.example.dto;

import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.model.DataProduct.DataProductItem;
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
        private DataProductListingItem dataProductListing;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DataProductListingItem {
        private String listingId;
        private String listingRevision;
        private String name;
        private String description;
        private String entityId;
        private String entityRevision;
        private String owningProjectId;
        private List<DataProductItem> items;
        private String createdAt;
        private String listingCreatedBy;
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

    public static SearchListingsResultItem fromDataProduct(DataProduct dp) {
        String listingId = dp.getListing() != null ? dp.getListing().getListingId() : dp.getListingId();
        String listingRev = dp.getListing() != null ? dp.getListing().getListingRevision() : "1";
        return SearchListingsResultItem.builder()
                .dataProductListing(DataProductListingItem.builder()
                        .listingId(listingId)
                        .listingRevision(listingRev)
                        .name(dp.getName())
                        .description(dp.getDescription())
                        .entityId(dp.getId())
                        .entityRevision(dp.getRevision())
                        .owningProjectId(dp.getOwningProjectId())
                        .items(dp.getItems())
                        .createdAt(dp.getCreatedAt())
                        .listingCreatedBy(dp.getCreatedBy())
                        .build())
                .build();
    }
}
