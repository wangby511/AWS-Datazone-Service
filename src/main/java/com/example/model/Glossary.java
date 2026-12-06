package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.GlossaryStatus;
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
public class Glossary {

    private String id;

    private String domainId;

    private String owningProjectId;

    private String name;

    private String description;

    private GlossaryStatus status;

    private List<String> usageRestrictions;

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

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PROJECT)
    public String getOwningProjectId() {
        return owningProjectId;
    }
}
