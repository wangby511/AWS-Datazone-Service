package com.example.dto;

import lombok.Data;

@Data
public class SearchUserProfilesRequest {
    private String userType;
    private String searchText;
    private Integer maxResults;
    private String nextToken;
}
