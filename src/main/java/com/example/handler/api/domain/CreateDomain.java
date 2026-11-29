package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateDomainRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.StatusEnums.DomainStatus;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;

import java.time.Instant;

public class CreateDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final ObjectMapper mapper;

    public CreateDomain(DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateDomainRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateDomainRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing domain name.", mapper);
            }
            if (reqBody.getDomainExecutionRole() == null || reqBody.getDomainExecutionRole().isBlank()) {
                return ResponseUtils.validationError("Missing domainExecutionRole.", mapper);
            }
            if (!reqBody.getDomainExecutionRole().matches(Constants.IAM_ROLE_ARN_REGEX)) {
                return ResponseUtils.validationError("Invalid domainExecutionRole format.", mapper);
            }
            if (reqBody.getServiceRole() != null && !reqBody.getServiceRole().isBlank()
                    && !reqBody.getServiceRole().matches(Constants.IAM_ROLE_ARN_REGEX)) {
                return ResponseUtils.validationError("Invalid serviceRole format.", mapper);
            }

            String id = IdUtils.generateDomainId();
            String now = Instant.now().toString();
            String domainVersion = (reqBody.getDomainVersion() != null && !reqBody.getDomainVersion().isBlank())
                    ? reqBody.getDomainVersion()
                    : Constants.DEFAULT_DOMAIN_VERSION;

            Domain domain = Domain.builder()
                    .id(id)
                    .arn(IdUtils.buildDomainArn(id))
                    .name(reqBody.getName())
                    .description(reqBody.getDescription())
                    .domainExecutionRole(reqBody.getDomainExecutionRole())
                    .serviceRole(reqBody.getServiceRole())
                    .kmsKeyIdentifier(reqBody.getKmsKeyIdentifier())
                    .rootDomainUnitId(IdUtils.generateDomainUnitId())
                    .portalUrl(IdUtils.buildPortalUrl(id))
                    .domainVersion(domainVersion)
                    .status(DomainStatus.AVAILABLE)
                    .tags(reqBody.getTags())
                    .createdAt(now)
                    .lastUpdatedAt(now)
                    .build();

            domainTable.putItem(domain);

            return ResponseUtils.json(201, domain, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating domain: " + e.getMessage(), mapper);
        }
    }
}
