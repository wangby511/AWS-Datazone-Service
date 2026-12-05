package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.DecisionCommentRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.SubscriptionRequest;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;

import java.time.Instant;
import java.util.Map;

public class RejectSubscriptionRequest implements RouteHandler {

    private final DynamoDbTable<SubscriptionRequest> requestTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public RejectSubscriptionRequest(DynamoDbTable<SubscriptionRequest> requestTable, ObjectMapper mapper) {
        this(requestTable, null, null, mapper);
    }

    public RejectSubscriptionRequest(
            DynamoDbTable<SubscriptionRequest> requestTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.requestTable = requestTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String identifier = (pathParams != null) ? pathParams.get("identifier") : null;

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!identifier.matches(Constants.SUBSCRIPTION_REQUEST_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid subscription request identifier format.", mapper);
            }

            DecisionCommentRequest reqBody = new DecisionCommentRequest();
            if (request.getBody() != null && !request.getBody().isBlank()) {
                try {
                    reqBody = mapper.readValue(request.getBody(), DecisionCommentRequest.class);
                } catch (JsonProcessingException e) {
                    return ResponseUtils.validationError("Invalid JSON request body.", mapper);
                }
            }

            SubscriptionRequest subReq = requestTable.getItem(Key.builder().partitionValue(identifier).build());
            if (subReq == null || !domainIdentifier.equals(subReq.getDomainId())) {
                return ResponseUtils.notFoundError("Subscription request not found in this domain.", mapper);
            }
            if (subReq.getStatus() != SubscriptionRequestStatus.PENDING) {
                return ResponseUtils.conflictError(
                        "Only PENDING subscription requests can be rejected (current status: " + subReq.getStatus() + ").",
                        mapper);
            }

            // RBAC check: caller must hold PROJECT_OWNER on the approver (producer) project
            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, subReq.getApproverProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
            subReq.setStatus(SubscriptionRequestStatus.REJECTED);
            subReq.setDecisionComment(reqBody.getDecisionComment());
            subReq.setReviewerId(caller);
            subReq.setUpdatedAt(now);
            subReq.setUpdatedBy(caller);

            requestTable.putItem(subReq);

            return ResponseUtils.json(200, subReq, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error rejecting subscription request: " + e.getMessage(), mapper);
        }
    }
}
