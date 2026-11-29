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
public class CustomParameter {
    private String keyName;
    private String name;
    private String value;
    private String defaultValue;
    private String description;
    private String fieldType;
    private Boolean isEditable;
    private Boolean isOptional;
    private Boolean isUpdateSupported;
}
