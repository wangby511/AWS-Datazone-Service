package com.example.utils;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class ResponseUtils {

    public static final String ERR_VALIDATION = "ValidationException";
    public static final String ERR_ACCESS_DENIED = "AccessDeniedException";
    public static final String ERR_NOT_FOUND = "ResourceNotFoundException";
    public static final String ERR_CONFLICT = "ConflictException";
    public static final String ERR_INTERNAL = "InternalServerException";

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
                .withBody("");
    }

    public static APIGatewayProxyResponseEvent error(int statusCode, String errorType, String message, ObjectMapper mapper) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("x-amzn-ErrorType", errorType);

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
