package com.example.dto;

import com.example.model.StatusEnums.ListingStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateListingChangeSetResponse {
    private String listingId;
    private String listingRevision;
    private ListingStatus status;
}
