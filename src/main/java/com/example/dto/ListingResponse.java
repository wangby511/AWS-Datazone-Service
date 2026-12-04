package com.example.dto;

import com.example.model.Asset;
import com.example.model.FormOutput;
import com.example.model.StatusEnums.ListingStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ListingResponse {
    private String id;
    private String listingRevision;
    private String domainId;
    private String name;
    private String description;
    private ListingStatus status;
    private ListingItem item;
    private String createdAt;
    private String createdBy;
    private String updatedAt;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ListingItem {
        private AssetListing assetListing;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssetListing {
        private String assetId;
        private String assetRevision;
        private String assetType;
        private String owningProjectId;
        private List<FormOutput> forms;
        private List<String> glossaryTerms;
        private String createdAt;
    }

    public static ListingResponse fromAsset(Asset asset) {
        String listingId = asset.getListing() != null ? asset.getListing().getListingId() : asset.getListingId();
        String listingRev = asset.getListing() != null ? asset.getListing().getListingRevision() : "1";
        ListingStatus status = asset.getListing() != null ? asset.getListing().getListingStatus() : null;

        return ListingResponse.builder()
                .id(listingId)
                .listingRevision(listingRev)
                .domainId(asset.getDomainId())
                .name(asset.getName())
                .description(asset.getDescription())
                .status(status)
                .item(ListingItem.builder()
                        .assetListing(AssetListing.builder()
                                .assetId(asset.getId())
                                .assetRevision(asset.getRevision())
                                .assetType(asset.getTypeIdentifier())
                                .owningProjectId(asset.getOwningProjectId())
                                .forms(asset.getFormsOutput())
                                .glossaryTerms(asset.getGlossaryTerms())
                                .createdAt(asset.getCreatedAt())
                                .build())
                        .build())
                .createdAt(asset.getCreatedAt())
                .createdBy(asset.getCreatedBy())
                .updatedAt(asset.getCreatedAt())
                .build();
    }
}
