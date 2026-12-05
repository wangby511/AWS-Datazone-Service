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

/**
 * AWS DataZone DomainUnit 组织单元实体（支持树状层级与 Owner 管理）。
 * PK: id; GSIs: by-domain (domainId), by-parent (parentDomainUnitId)
 */
@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DomainUnit {

    private String id;
    private String domainId;
    private String name;
    private String description;
    private String parentDomainUnitId;
    private List<String> ancestorDomainUnitIds;
    private List<DomainUnitOwnerProperties> owners;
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

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PARENT)
    public String getParentDomainUnitId() {
        return parentDomainUnitId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DomainUnitOwnerProperties {
        private DomainUnitUserProperties user;
        private DomainUnitGroupProperties group;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DomainUnitUserProperties {
        private String userId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DomainUnitGroupProperties {
        private String groupId;
    }
}
