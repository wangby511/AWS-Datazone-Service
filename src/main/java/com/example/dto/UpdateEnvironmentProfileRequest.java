package com.example.dto;

import com.example.model.CustomParameter;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateEnvironmentProfileRequest {
    private String name;
    private String description;
    private String awsAccountId;
    private String awsAccountRegion;
    private List<CustomParameter> userParameters;
}
