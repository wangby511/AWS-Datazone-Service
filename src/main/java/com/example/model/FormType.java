package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.FormTypeStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class FormType {

    /**
     * Internal DynamoDB partition key: "<domainId>#<name>".
     */
    private String typeKey;

    /**
     * Internal DynamoDB sort key: "LATEST" for active latest snapshot, or "REV#<n>" for immutable revisions.
     */
    private String revisionKey;

    private String name;

    private String revision;

    private String domainId;

    private String owningProjectId;

    private String originDomainId;

    private String originProjectId;

    private String description;

    private FormTypeModel model;

    private FormTypeStatus status;

    private String createdAt;

    private String createdBy;

    @JsonIgnore
    @DynamoDbPartitionKey
    public String getTypeKey() {
        return typeKey;
    }

    @JsonIgnore
    @DynamoDbSortKey
    @DynamoDbSecondarySortKey(indexNames = {Constants.GSI_BY_DOMAIN, Constants.GSI_BY_PROJECT})
    public String getRevisionKey() {
        return revisionKey;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_PROJECT)
    public String getOwningProjectId() {
        return owningProjectId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FormTypeModel {
        private String smithy;
    }
}
