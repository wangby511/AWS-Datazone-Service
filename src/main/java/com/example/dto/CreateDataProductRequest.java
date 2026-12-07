package com.example.dto;

import lombok.Data;

import java.util.List;

@Data
public class CreateDataProductRequest {
    private String name;
    private String description;
    private String owningProjectIdentifier;
    private List<DataProductItemInput> items;
    private List<FormInput> formsInput;
    private List<String> glossaryTerms;
    private String clientToken;

    @Data
    public static class DataProductItemInput {
        private String itemType;
        private String identifier;
        private String revision;
        private List<String> glossaryTerms;
    }
}
