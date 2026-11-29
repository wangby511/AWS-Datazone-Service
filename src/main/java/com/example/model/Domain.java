package com.example.model;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import com.example.model.StatusEnums.DomainStatus;
import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.Map;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Domain {

    private String id;

    private String arn;

    private String name;

    private String description;

    private String domainExecutionRole; // IAM 执行角色 ARN

    private String serviceRole; // 服务角色 ARN (可选)

    private String kmsKeyIdentifier;

    private String rootDomainUnitId;

    private String portalUrl;

    private String domainVersion;

    private DomainStatus status; // 生命周期状态 (e.g., CREATING, AVAILABLE, DELETING)

    private Map<String, String> tags;

    private String createdAt;

    private String lastUpdatedAt;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }
}
