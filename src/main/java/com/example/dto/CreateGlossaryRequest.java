package com.example.dto;

import lombok.Data;

import java.util.List;

@Data
public class CreateGlossaryRequest {
    private String name;
    private String description;
    private String owningProjectIdentifier;
    private String status;
    private List<String> usageRestrictions;
    private String clientToken;
}
