package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.FilterStatus;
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
public class AssetFilter {

    private String id;

    private String domainId;

    private String assetId;

    private String name;

    private String description;

    private AssetFilterConfiguration configuration;

    private List<String> effectiveColumnNames;

    private String effectiveRowFilter;

    private FilterStatus status;

    private String errorMessage;

    private String createdAt;

    private String createdBy;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainId() {
        return domainId;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_ASSET)
    public String getAssetId() {
        return assetId;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssetFilterConfiguration {
        private ColumnFilterConfiguration columnConfiguration;
        private RowFilterConfiguration rowConfiguration;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ColumnFilterConfiguration {
        private List<String> includedColumnNames;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RowFilterConfiguration {
        private RowFilter rowFilter;
        private Boolean sensitive;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RowFilter {
        private RowFilterExpression expression;
        private List<RowFilter> and;
        private List<RowFilter> or;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RowFilterExpression {
        private ComparisonExpression equalTo;
        private ComparisonExpression notEqualTo;
        private ComparisonExpression greaterThan;
        private ComparisonExpression lessThan;
        private ComparisonExpression greaterThanOrEqualTo;
        private ComparisonExpression lessThanOrEqualTo;
        private ComparisonExpression like;
        private ComparisonExpression notLike;
        private ListComparisonExpression in;
        private ListComparisonExpression notIn;
        private ColumnOnlyExpression isNull;
        private ColumnOnlyExpression isNotNull;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ComparisonExpression {
        private String columnName;
        private String value;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ListComparisonExpression {
        private String columnName;
        private List<String> values;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ColumnOnlyExpression {
        private String columnName;
    }
}
