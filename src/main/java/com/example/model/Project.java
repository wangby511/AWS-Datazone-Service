package com.example.model;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import com.example.constant.Constants;
import com.example.model.StatusEnums.ProjectStatus;
import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.List;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Project {

    private String id;

    private String domainId;

    private String domainUnitId;

    private String name;

    private String description;

    private List<String> glossaryTerms;

    private String projectProfileId;

    private ProjectStatus projectStatus;

    private String createdAt;

    private String createdBy;

    private String lastUpdatedAt;

    private String lastUpdatedBy;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN_UNIT)
    public String getDomainUnitId() {
        return domainUnitId;
    }
}
