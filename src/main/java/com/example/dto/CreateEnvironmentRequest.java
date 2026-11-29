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
public class CreateEnvironmentRequest {
    private String name;
    private String description;
    private String projectIdentifier;
    private String environmentProfileIdentifier;
    private String environmentBlueprintIdentifier;
    private String environmentAccountIdentifier;
    private String environmentAccountRegion;
    private String environmentConfigurationId;
    private String environmentConfigurationName;
    private Integer deploymentOrder;
    private List<String> glossaryTerms;
    private List<EnvironmentParameter> userParameters;
}
