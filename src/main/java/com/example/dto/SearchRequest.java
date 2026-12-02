package com.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchRequest {
    private String searchScope;
    private String owningProjectIdentifier;
    private String searchText;
    private Integer maxResults;
    private String nextToken;
}
