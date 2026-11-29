package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.EnvironmentStatus;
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
public class Environment {

    private String id;

    private String domainId;

    private String projectId;

    private String environmentProfileId;

    private String environmentBlueprintId;

    private String environmentConfigurationId;

    private String environmentConfigurationName;

    private String name;

    private String description;

    private String awsAccountId;

    private String awsAccountRegion;

    private String provider;

    private EnvironmentStatus status;

    private List<String> glossaryTerms;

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

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PROFILE)
    public String getEnvironmentProfileId() {
        return environmentProfileId;
    }
}
