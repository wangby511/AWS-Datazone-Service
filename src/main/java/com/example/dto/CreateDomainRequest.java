package com.example.dto;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateDomainRequest {
    private String name;
    private String description;
    private String domainExecutionRole;
    private String serviceRole;
    private String kmsKeyIdentifier;
    private String clientToken;
    private String domainVersion;
    private Map<String, String> tags;
}
