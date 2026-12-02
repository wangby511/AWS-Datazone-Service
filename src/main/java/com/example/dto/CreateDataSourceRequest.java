package com.example.dto;

import com.example.model.DataSourceConfiguration;
import com.example.model.RecommendationConfiguration;
import com.example.model.ScheduleConfiguration;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateDataSourceRequest {
    private String name;
    private String description;
    private String projectIdentifier;
    private String environmentIdentifier;
    private String connectionIdentifier;
    private String type;
    private String enableSetting;
    private Boolean publishOnImport;
    private DataSourceConfiguration configuration;
    private List<FormInput> assetFormsInput;
    private RecommendationConfiguration recommendation;
    private ScheduleConfiguration schedule;
    private String clientToken;
}
