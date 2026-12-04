package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSubscriptionGrantRequest {
    private String environmentIdentifier;
    private String subscriptionTargetIdentifier;
    private GrantedEntityInput grantedEntity;
    private List<AssetTargetNameMap> assetTargetNames;
    private String clientToken;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GrantedEntityInput {
        private ListingRevisionInput listing;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ListingRevisionInput {
        private String identifier;
        private String revision;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssetTargetNameMap {
        private String assetId;
        private String targetName;
    }
}
