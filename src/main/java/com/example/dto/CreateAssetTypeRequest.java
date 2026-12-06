package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
public class CreateAssetTypeRequest {
    private String name;
    private String description;
    private String owningProjectIdentifier;
    private Map<String, FormEntryInput> formsInput;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FormEntryInput {
        private String typeIdentifier;
        private String typeRevision;
        private Boolean required;
    }
}
