package com.example.utils;

import com.example.model.AsyncTaskMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/**
 * Publishes asynchronous control-plane work items to SQS.
 * When no queue URL is configured (e.g., legacy synchronous unit tests), {@link #isAsyncEnabled()} returns {@code false}.
 */
public interface AsyncTaskPublisher {

    boolean isAsyncEnabled();

    void publish(AsyncTaskMessage message);

    static AsyncTaskPublisher disabled() {
        return new AsyncTaskPublisher() {
            @Override
            public boolean isAsyncEnabled() {
                return false;
            }

            @Override
            public void publish(AsyncTaskMessage message) {
                // No-op when async queue is disabled
            }
        };
    }

    static AsyncTaskPublisher sqs(SqsClient sqsClient, String queueUrl, ObjectMapper mapper) {
        if (sqsClient == null || queueUrl == null || queueUrl.isBlank()) {
            return disabled();
        }
        return new SqsAsyncTaskPublisher(sqsClient, queueUrl, mapper);
    }

    class SqsAsyncTaskPublisher implements AsyncTaskPublisher {

        private final SqsClient sqsClient;
        private final String queueUrl;
        private final ObjectMapper mapper;

        public SqsAsyncTaskPublisher(SqsClient sqsClient, String queueUrl, ObjectMapper mapper) {
            this.sqsClient = sqsClient;
            this.queueUrl = queueUrl;
            this.mapper = mapper;
        }

        @Override
        public boolean isAsyncEnabled() {
            return true;
        }

        @Override
        public void publish(AsyncTaskMessage message) {
            try {
                String payload = mapper.writeValueAsString(message);
                sqsClient.sendMessage(SendMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .messageBody(payload)
                        .build());
            } catch (Exception e) {
                throw new IllegalStateException(
                        "Failed to enqueue async control-plane task " + message.getTaskType()
                                + " for resource " + message.getResourceId() + ": " + e.getMessage(),
                        e);
            }
        }
    }
}
