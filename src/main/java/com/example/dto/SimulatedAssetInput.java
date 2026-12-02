package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 模拟 DataSourceRun 扫描发现的外部元数据项（用于本地/Mock 服务模拟导入或更新 Asset）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulatedAssetInput {
    private String name;
    private String externalIdentifier;
    private String description;
    private String typeIdentifier;
    private List<FormInput> readOnlyForms;
}
