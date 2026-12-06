package com.example.dto;

import lombok.Data;

import java.util.List;

@Data
public class UpdateGlossaryRequest {
    private String name;
    private String description;
    private String status;
    private List<String> usageRestrictions;
    private String clientToken;
}
