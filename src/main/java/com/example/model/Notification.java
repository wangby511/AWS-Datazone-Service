package com.example.model;

import com.example.constant.Constants;
import com.example.model.StatusEnums.NotificationResourceType;
import com.example.model.StatusEnums.NotificationRole;
import com.example.model.StatusEnums.NotificationType;
import com.example.model.StatusEnums.TaskStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;

import java.util.Map;

/**
 * Domain notification record aligned with AWS DataZone {@code NotificationOutput}
 * emitted by the asynchronous control-plane worker upon state transitions.
 */
@DynamoDbBean
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Notification {

    private String id;

    private String domainIdentifier;

    private NotificationType type;

    private String title;

    private String message;

    private Topic topic;

    private TaskStatus taskStatus;

    private String actionLink;

    private String creationTimestamp;

    private String lastUpdatedTimestamp;

    private Map<String, String> metadata;

    @DynamoDbPartitionKey
    public String getId() {
        return id;
    }

    @DynamoDbSecondaryPartitionKey(indexNames = Constants.GSI_BY_DOMAIN)
    public String getDomainIdentifier() {
        return domainIdentifier;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Topic {
        private String subject;
        private NotificationResource resource;
        private NotificationRole role;
    }

    @DynamoDbBean
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotificationResource {
        private NotificationResourceType type;
        private String id;
        private String name;
    }
}
