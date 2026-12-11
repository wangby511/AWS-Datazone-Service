package com.example.handler.api.notification;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Notification;
import com.example.model.StatusEnums.NotificationType;
import com.example.model.StatusEnums.TaskStatus;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code GET /v2/domains/{domainIdentifier}/notifications} — lists domain notifications
 * (aligned with AWS DataZone {@code ListNotifications}).
 */
public class ListNotifications implements RouteHandler {

    private final DynamoDbTable<Notification> notificationTable;
    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public ListNotifications(
            DynamoDbTable<Notification> notificationTable,
            DynamoDbTable<Domain> domainTable,
            ObjectMapper mapper) {
        this.notificationTable = notificationTable;
        this.domainTable = domainTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            if (domainIdentifier == null || domainIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing domainIdentifier.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            NotificationType typeFilter = null;
            TaskStatus taskStatusFilter = null;
            Set<String> subjectFilter = null;
            String afterTimestamp = null;
            String beforeTimestamp = null;
            int maxResults = Constants.DEFAULT_MAX_RESULTS;
            int offset = 0;

            if (queryParams != null) {
                if (queryParams.get("type") != null && !queryParams.get("type").isBlank()) {
                    try {
                        typeFilter = NotificationType.valueOf(queryParams.get("type"));
                    } catch (IllegalArgumentException e) {
                        return ResponseUtils.validationError("Invalid type: " + queryParams.get("type"), mapper);
                    }
                }
                if (queryParams.get("taskStatus") != null && !queryParams.get("taskStatus").isBlank()) {
                    try {
                        taskStatusFilter = TaskStatus.valueOf(queryParams.get("taskStatus"));
                    } catch (IllegalArgumentException e) {
                        return ResponseUtils.validationError("Invalid taskStatus: " + queryParams.get("taskStatus"), mapper);
                    }
                }
                if (queryParams.get("subjects") != null && !queryParams.get("subjects").isBlank()) {
                    subjectFilter = new HashSet<>();
                    Arrays.stream(queryParams.get("subjects").split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .forEach(subjectFilter::add);
                }
                afterTimestamp = queryParams.get("afterTimestamp");
                beforeTimestamp = queryParams.get("beforeTimestamp");

                if (queryParams.get("maxResults") != null && !queryParams.get("maxResults").isBlank()) {
                    try {
                        maxResults = Integer.parseInt(queryParams.get("maxResults"));
                        if (maxResults < Constants.MIN_MAX_RESULTS || maxResults > Constants.MAX_MAX_RESULTS) {
                            return ResponseUtils.validationError("maxResults must be between 1 and 50.", mapper);
                        }
                    } catch (NumberFormatException e) {
                        return ResponseUtils.validationError("Invalid maxResults parameter.", mapper);
                    }
                }
                if (queryParams.get("nextToken") != null && !queryParams.get("nextToken").isBlank()) {
                    try {
                        offset = Integer.parseInt(queryParams.get("nextToken"));
                        if (offset < 0) {
                            return ResponseUtils.validationError("Invalid nextToken.", mapper);
                        }
                    } catch (NumberFormatException e) {
                        return ResponseUtils.validationError("Invalid nextToken.", mapper);
                    }
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            List<Notification> matched = new ArrayList<>();
            if (notificationTable != null) {
                var idx = notificationTable.index(Constants.GSI_BY_DOMAIN);
                if (idx != null) {
                    QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                            .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainIdentifier).build()))
                            .build();
                    var pages = idx.query(queryReq);
                    if (pages != null) {
                        for (var page : pages) {
                            for (Notification n : page.items()) {
                                if (typeFilter != null && n.getType() != typeFilter) {
                                    continue;
                                }
                                if (taskStatusFilter != null && n.getTaskStatus() != taskStatusFilter) {
                                    continue;
                                }
                                if (subjectFilter != null && !subjectFilter.isEmpty()) {
                                    String subj = (n.getTopic() != null) ? n.getTopic().getSubject() : null;
                                    if (subj == null || !subjectFilter.contains(subj)) {
                                        continue;
                                    }
                                }
                                if (afterTimestamp != null && !afterTimestamp.isBlank()
                                        && n.getCreationTimestamp() != null
                                        && n.getCreationTimestamp().compareTo(afterTimestamp) < 0) {
                                    continue;
                                }
                                if (beforeTimestamp != null && !beforeTimestamp.isBlank()
                                        && n.getCreationTimestamp() != null
                                        && n.getCreationTimestamp().compareTo(beforeTimestamp) > 0) {
                                    continue;
                                }
                                matched.add(n);
                            }
                        }
                    }
                }
            }

            // Most recent notifications first
            matched.sort(Comparator.comparing(
                    (Notification n) -> n.getCreationTimestamp() != null ? n.getCreationTimestamp() : "",
                    Comparator.reverseOrder()));

            int total = matched.size();
            int fromIdx = Math.min(offset, total);
            int toIdx = Math.min(fromIdx + maxResults, total);
            List<Notification> pageItems = matched.subList(fromIdx, toIdx);
            String newNextToken = (toIdx < total) ? String.valueOf(toIdx) : null;

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("notifications", pageItems);
            if (newNextToken != null) {
                resp.put("nextToken", newNextToken);
            }
            return ResponseUtils.json(200, resp, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error listing notifications: " + e.getMessage(), mapper);
        }
    }
}
