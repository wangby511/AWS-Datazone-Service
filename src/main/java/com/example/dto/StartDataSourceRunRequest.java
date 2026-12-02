package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StartDataSourceRunRequest {
    private String clientToken;

    /**
     * Optional mock extension: allows simulating external tables/assets discovered during this run.
     */
    private List<SimulatedAssetInput> simulatedAssets;
}
