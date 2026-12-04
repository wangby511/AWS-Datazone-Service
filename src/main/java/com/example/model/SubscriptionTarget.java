package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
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
public class SubscriptionTarget {

    private String id;

    private String domainId;

    private String projectId;

    private String environmentId;

    private String name;

    private String type;

    private String provider;

    private String manageAccessRole;

    private List<String> applicableAssetTypes;

    private List<String> authorizedPrincipals;

    private SubscriptionGrantCreationMode subscriptionGrantCreationMode;

    private List<SubscriptionTargetForm> subscriptionTargetConfig;

    private String createdAt;

    private String createdBy;

    private String updatedAt;

    private String updatedBy;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_ENVIRONMENT)
    public String getEnvironmentId() {
        return environmentId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PROJECT)
    public String getProjectId() {
        return projectId;
    }
}
