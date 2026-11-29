package com.example.model;

import com.example.constant.Constants;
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
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EnvironmentProfile {

    private String id;

    private String domainId;

    private String projectId;

    private String environmentBlueprintId;

    private String name;

    private String description;

    private String awsAccountId;

    private String awsAccountRegion;

    private List<CustomParameter> userParameters;

    private String createdAt;

    private String createdBy;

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
}
