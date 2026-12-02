package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.DataSourceRunStatus;
import com.example.model.StatusEnums.DataSourceRunType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DataSourceRun {

    private String id;

    private String domainId;

    private String projectId;

    private String dataSourceId;

    private DataSourceRunStatus status;

    private DataSourceRunType type;

    private String dataSourceConfigurationSnapshot;

    private RunStatisticsForAssets runStatisticsForAssets;

    private DataSourceErrorMessage errorMessage;

    private String createdAt;

    private String startedAt;

    private String stoppedAt;

    private String updatedAt;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DATA_SOURCE)
    public String getDataSourceId() {
        return dataSourceId;
    }
}
