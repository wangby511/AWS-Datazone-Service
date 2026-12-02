package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceStatus;
import com.example.model.StatusEnums.EnableSetting;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

import java.util.List;

@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class DataSource {

    private String id;

    private String domainId;

    private String projectId;

    /**
     * Domain V1 binding: Environment ID. Nullable in Domain V2 when bound via connectionId.
     */
    private String environmentId;

    /**
     * Domain V2 binding: Connection ID. Nullable in Domain V1 when bound via environmentId.
     */
    private String connectionId;

    private String name;

    private String description;

    private String type;

    private DataSourceStatus status;

    private EnableSetting enableSetting;

    private Boolean publishOnImport;

    private DataSourceConfiguration configuration;

    private List<FormOutput> assetFormsOutput;

    private RecommendationConfiguration recommendation;

    private ScheduleConfiguration schedule;

    private DataSourceErrorMessage errorMessage;

    private Integer lastRunAssetCount;

    private String lastRunAt;

    private DataSourceErrorMessage lastRunErrorMessage;

    private DataSourceRunStatus lastRunStatus;

    private String createdAt;

    private String updatedAt;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PROJECT)
    public String getProjectId() {
        return projectId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_ENVIRONMENT)
    public String getEnvironmentId() {
        return environmentId;
    }
}
