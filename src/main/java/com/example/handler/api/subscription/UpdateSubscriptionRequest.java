package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.UpdateSubscriptionRequestInput;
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

public class UpdateSubscriptionRequest implements RouteHandler {

    private final DynamoDbTable<SubscriptionRequest> requestTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public UpdateSubscriptionRequest(DynamoDbTable<SubscriptionRequest> requestTable, ObjectMapper mapper) {
        this(requestTable, null, null, mapper);
    }

    public UpdateSubscriptionRequest(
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
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            UpdateSubscriptionRequestInput reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), UpdateSubscriptionRequestInput.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getRequestReason() == null || reqBody.getRequestReason().isBlank()) {
                return ResponseUtils.validationError("requestReason must not be blank.", mapper);
            }

            SubscriptionRequest existing = requestTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Subscription request not found in this domain.", mapper);
            }
            if (existing.getStatus() != SubscriptionRequestStatus.PENDING) {
                return ResponseUtils.conflictError(
                        "Cannot update subscription request in status " + existing.getStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, existing.getRequesterProjectId(),
                    AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            existing.setRequestReason(reqBody.getRequestReason());
            existing.setUpdatedAt(Instant.now().toString());
            existing.setUpdatedBy(CallerContextUtils.resolveCallerId(request));

            requestTable.putItem(existing);

            return ResponseUtils.json(200, existing, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error updating subscription request: " + e.getMessage(), mapper);
        }
    }
}
