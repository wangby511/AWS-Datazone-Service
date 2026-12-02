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
public class CreateAssetRequest {
    private String name;
    private String description;
    private String owningProjectIdentifier;
    private String typeIdentifier;
    private String typeRevision;
    private String externalIdentifier;
    private List<FormInput> formsInput;
    private List<String> glossaryTerms;
    private String clientToken;
}
