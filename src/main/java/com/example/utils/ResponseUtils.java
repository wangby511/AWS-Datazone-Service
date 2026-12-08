package com.example.utils;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class ResponseUtils {

    public static final String ERR_VALIDATION = "ValidationException";
    public static final String ERR_ACCESS_DENIED = "AccessDeniedException";
    public static final String ERR_NOT_FOUND = "ResourceNotFoundException";
    public static final String ERR_CONFLICT = "ConflictException";
    public static final String ERR_INTERNAL = "InternalServerException";

    /**
     * Resolves an AWS request correlation ID using Lambda Context -> API Gateway RequestContext -> random UUID.
     */
    public static String resolveRequestId(APIGatewayProxyRequestEvent request, Context context) {
        if (context != null && context.getAwsRequestId() != null && !context.getAwsRequestId().isBlank()) {
            return context.getAwsRequestId().trim();
        }
        if (request != null
                && request.getRequestContext() != null
                && request.getRequestContext().getRequestId() != null
                && !request.getRequestContext().getRequestId().isBlank()) {
            return request.getRequestContext().getRequestId().trim();
        }
        return UUID.randomUUID().toString();
    }

    /**
     * Attaches {@code x-amzn-RequestId} to any API Gateway response (including 204 empty responses and errors).
     */
    public static APIGatewayProxyResponseEvent withRequestId(
            APIGatewayProxyResponseEvent response,
            String requestId) {
        if (response == null) {
            return null;
        }
        Map<String, String> headers = (response.getHeaders() != null)
                ? new HashMap<>(response.getHeaders())
                : new HashMap<>();
        if (requestId != null && !requestId.isBlank()) {
            headers.put(Constants.REQUEST_ID_HEADER, requestId);
        }
        response.setHeaders(headers);
        return response;
    }

    public static APIGatewayProxyResponseEvent json(int statusCode, Object body, ObjectMapper mapper) {
        try {
            Map<String, String> headers = new HashMap<>();
            headers.put("Content-Type", "application/json");
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(statusCode)
                    .withHeaders(headers)
                    .withBody(mapper.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            return internalError("Failed to serialize response: " + e.getMessage(), mapper);
        }
    }

    public static APIGatewayProxyResponseEvent empty(int statusCode) {
        return new APIGatewayProxyResponseEvent()
                .withStatusCode(statusCode)
                .withHeaders(new HashMap<>())
                .withBody("");
    }

    public static APIGatewayProxyResponseEvent error(int statusCode, String errorType, String message, ObjectMapper mapper) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put(Constants.ERROR_TYPE_HEADER, errorType);

        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("code", errorType);
        payload.put("message", message);

        String body;
        try {
            body = mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            body = "{\"code\":\"" + errorType + "\",\"message\":\"Unexpected serialization error\"}";
        }

        return new APIGatewayProxyResponseEvent()
                .withStatusCode(statusCode)
                .withHeaders(headers)
                .withBody(body);
    }

    public static APIGatewayProxyResponseEvent validationError(String message, ObjectMapper mapper) {
        return error(400, ERR_VALIDATION, message, mapper);
    }

    public static APIGatewayProxyResponseEvent accessDeniedError(String message, ObjectMapper mapper) {
        return error(403, ERR_ACCESS_DENIED, message, mapper);
    }

    public static APIGatewayProxyResponseEvent notFoundError(String message, ObjectMapper mapper) {
        return error(404, ERR_NOT_FOUND, message, mapper);
    }

    public static APIGatewayProxyResponseEvent conflictError(String message, ObjectMapper mapper) {
        return error(409, ERR_CONFLICT, message, mapper);
    }

    public static APIGatewayProxyResponseEvent internalError(String message, ObjectMapper mapper) {
        return error(500, ERR_INTERNAL, message, mapper);
    }
}
