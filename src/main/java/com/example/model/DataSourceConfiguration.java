package com.example.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;

import java.util.List;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DataSourceConfiguration {

    private GlueRunConfiguration glueRunConfiguration;
    private RedshiftRunConfiguration redshiftRunConfiguration;

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GlueRunConfiguration {
        private String dataAccessRole;
        private Boolean autoImportDataQualityResult;
        private List<RelationalFilterConfiguration> relationalFilterConfigurations;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RedshiftRunConfiguration {
        private String dataAccessRole;
        private List<RelationalFilterConfiguration> relationalFilterConfigurations;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RelationalFilterConfiguration {
        private String databaseName;
        private String schemaName;
        private List<FilterExpression> filterExpressions;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FilterExpression {
        private String type; // INCLUDE | EXCLUDE
        private String expression;
    }
}
