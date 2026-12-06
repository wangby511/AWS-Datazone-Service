package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.GlossaryTermStatus;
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
public class GlossaryTerm {

    private String id;

    private String domainId;

    private String glossaryId;

    private String name;

    private String shortDescription;

    private String longDescription;

    private GlossaryTermStatus status;

    private TermRelations termRelations;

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

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_GLOSSARY)
    public String getGlossaryId() {
        return glossaryId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TermRelations {
        private List<String> isA;
        private List<String> classifies;
    }
}
