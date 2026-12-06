package com.example.dto;

import lombok.Data;

@Data
public class SearchTypesRequest {
    private String searchScope;
    private Boolean managed;
    private String searchText;
    private Integer maxResults;
    private String nextToken;
}
