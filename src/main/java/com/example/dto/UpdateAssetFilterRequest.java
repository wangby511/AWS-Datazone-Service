package com.example.dto;

import com.example.model.AssetFilter.AssetFilterConfiguration;
import lombok.Data;

@Data
public class UpdateAssetFilterRequest {
    private String name;
    private String description;
    private AssetFilterConfiguration configuration;
}
