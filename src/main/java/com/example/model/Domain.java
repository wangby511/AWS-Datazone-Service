package com.example.model;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import com.example.model.StatusEnums.DomainStatus;
import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Domain {

    private String identifier;

    private String name;

    private String description;

    private String domainExecutionRole; // IAM 执行角色 ARN

    private DomainStatus status; // 生命周期状态 (e.g., CREATING, AVAILABLE)

    @DynamoDbPartitionKey
    public String getIdentifier() {
        return identifier;
    }
}
