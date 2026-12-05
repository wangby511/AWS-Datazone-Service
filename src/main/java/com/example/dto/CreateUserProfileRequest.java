package com.example.dto;

import lombok.Data;

@Data
public class CreateUserProfileRequest {
    private String userIdentifier;
    private String userType;
    private String sessionName;
    private String clientToken;
}
