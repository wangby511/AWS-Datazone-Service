package com.example.dto;

import com.example.model.SubscriptionGrant.FailureCause;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateSubscriptionGrantStatusRequest {
    private String status;
    private String targetName;
    private FailureCause failureCause;
}
