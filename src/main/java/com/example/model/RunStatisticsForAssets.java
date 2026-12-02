package com.example.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;

@DynamoDbBean
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RunStatisticsForAssets {
    private Integer added;
    private Integer updated;
    private Integer unchanged;
    private Integer skipped;
    private Integer failed;
}
