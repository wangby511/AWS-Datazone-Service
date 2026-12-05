package com.example.dto;

import lombok.Data;

@Data
public class CreateDomainUnitRequest {
    private String name;
    private String description;
    private String parentDomainUnitIdentifier;
    private String clientToken;
}
