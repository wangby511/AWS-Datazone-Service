package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateListingChangeSetRequest {
    private String action;
    private String entityIdentifier;
    private String entityType;
    private String entityRevision;
    private String clientToken;
}
