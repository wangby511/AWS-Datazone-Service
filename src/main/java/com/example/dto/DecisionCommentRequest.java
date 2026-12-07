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
public class DecisionCommentRequest {
    private String decisionComment;
    private List<AcceptedAssetScope> assetScopes;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AcceptedAssetScope {
        private String assetId;
        private List<String> filterIds;
    }
}
