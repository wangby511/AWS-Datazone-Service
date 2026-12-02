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
public class CreateAssetRevisionRequest {
    private String name;
    private String description;
    private String typeRevision;
    private List<FormInput> formsInput;
    private List<String> glossaryTerms;
    private String clientToken;
}
