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
public class UpdateDataSourceRequest {
    private String name;
    private String description;
    private String enableSetting;
    private Boolean publishOnImport;
    private Boolean retainPermissionsOnRevokeFailure;
    private DataSourceConfiguration configuration;
    private List<FormInput> assetFormsInput;
    private RecommendationConfiguration recommendation;
    private ScheduleConfiguration schedule;
}
