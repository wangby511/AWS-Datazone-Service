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
public class CreateSubscriptionRequestInput {
    private String requestReason;
    private List<SubscribedListingInput> subscribedListings;
    private List<SubscribedPrincipalInput> subscribedPrincipals;
    private String clientToken;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubscribedListingInput {
        private String identifier;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubscribedPrincipalInput {
        private SubscribedProjectInput project;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubscribedProjectInput {
        private String identifier;
    }
}
