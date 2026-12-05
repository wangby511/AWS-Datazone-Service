package com.example.dto;

import lombok.Data;

@Data
public class UpdateUserProfileRequest {
    private String status;
    private String type;
    private String sessionName;
}
