package com.example.dto;

import lombok.Data;

@Data
public class ProjectMembershipRequest {
    private MemberInput member;
    private String designation;

    @Data
    public static class MemberInput {
        private String userIdentifier;
        private String groupIdentifier;
    }
}
