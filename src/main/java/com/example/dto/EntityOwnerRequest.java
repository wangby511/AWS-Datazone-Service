package com.example.dto;

import lombok.Data;

@Data
public class EntityOwnerRequest {
    private OwnerInput owner;
    private String clientToken;

    @Data
    public static class OwnerInput {
        private OwnerUserInput user;
        private OwnerGroupInput group;
    }

    @Data
    public static class OwnerUserInput {
        private String userIdentifier;
    }

    @Data
    public static class OwnerGroupInput {
        private String groupIdentifier;
    }
}
