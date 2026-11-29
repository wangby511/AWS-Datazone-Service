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
public class UpdateEnvironmentRequest {
    private String name;
    private String description;
    private List<String> glossaryTerms;
    private List<EnvironmentParameter> userParameters;
}
