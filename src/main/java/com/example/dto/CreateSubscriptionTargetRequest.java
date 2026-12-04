package com.example.dto;

import com.example.model.SubscriptionTargetForm;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSubscriptionTargetRequest {
    private String name;
    private String type;
    private String provider;
    private String manageAccessRole;
    private List<String> applicableAssetTypes;
    private List<String> authorizedPrincipals;
    private String subscriptionGrantCreationMode;
    private List<SubscriptionTargetForm> subscriptionTargetConfig;
    private String clientToken;
}
