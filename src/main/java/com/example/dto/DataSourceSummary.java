package com.example.dto;

import com.example.model.DataSource;
import com.example.model.DataSourceErrorMessage;
import com.example.model.ScheduleConfiguration;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.EnableSetting;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ListDataSources 响应中的摘要结构（对齐 AWS DataZone DataSourceSummary）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DataSourceSummary {
    private String dataSourceId;
    private String domainId;
    private String projectId;
    private String environmentId;
    private String connectionId;
    private String name;
    private String description;
    private String type;
    private DataSourceStatus status;
    private EnableSetting enableSetting;
    private ScheduleConfiguration schedule;
    private DataSourceErrorMessage errorMessage;
    private Integer lastRunAssetCount;
    private String lastRunAt;
    private DataSourceErrorMessage lastRunErrorMessage;
    private DataSourceRunStatus lastRunStatus;
    private String createdAt;
    private String updatedAt;

    public static DataSourceSummary fromDataSource(DataSource ds) {
        return DataSourceSummary.builder()
                .dataSourceId(ds.getId())
                .domainId(ds.getDomainId())
                .projectId(ds.getProjectId())
                .environmentId(ds.getEnvironmentId())
                .connectionId(ds.getConnectionId())
                .name(ds.getName())
                .description(ds.getDescription())
                .type(ds.getType())
                .status(ds.getStatus())
                .enableSetting(ds.getEnableSetting())
                .schedule(ds.getSchedule())
                .errorMessage(ds.getErrorMessage())
                .lastRunAssetCount(ds.getLastRunAssetCount())
                .lastRunAt(ds.getLastRunAt())
                .lastRunErrorMessage(ds.getLastRunErrorMessage())
                .lastRunStatus(ds.getLastRunStatus())
                .createdAt(ds.getCreatedAt())
                .updatedAt(ds.getUpdatedAt())
                .build();
    }
}
