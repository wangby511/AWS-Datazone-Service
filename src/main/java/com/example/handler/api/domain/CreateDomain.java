package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateDomainRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.DomainUnit.DomainUnitOwnerProperties;
import com.example.model.DomainUnit.DomainUnitUserProperties;
import com.example.model.StatusEnums.DomainStatus;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

public class CreateDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final ObjectMapper mapper;

    public CreateDomain(DynamoDbTable<Domain> domainTable, ObjectMapper mapper) {
        this(domainTable, null, mapper);
    }

    public CreateDomain(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.domainUnitTable = domainUnitTable;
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
            String rootDomainUnitId = IdUtils.generateDomainUnitId();
            String now = Instant.now().toString();
            String caller = CallerContextUtils.resolveCallerId(request);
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
                    .rootDomainUnitId(rootDomainUnitId)
                    .portalUrl(IdUtils.buildPortalUrl(id))
                    .domainVersion(domainVersion)
                    .status(DomainStatus.AVAILABLE)
                    .tags(reqBody.getTags())
                    .createdAt(now)
                    .lastUpdatedAt(now)
                    .build();

            domainTable.putItem(domain);

            // Auto-provision the root DomainUnit record matching domain.rootDomainUnitId
            if (domainUnitTable != null) {
                CallerContextUtils.CallerIdentity callerIdentity = CallerContextUtils.resolveCallerIdentity(request);
                List<DomainUnitOwnerProperties> rootOwners = callerIdentity.isSystem()
                        ? Collections.emptyList()
                        : List.of(DomainUnitOwnerProperties.builder()
                                .user(DomainUnitUserProperties.builder().userId(callerIdentity.stablePrincipalId()).build())
                                .build());

                DomainUnit rootUnit = DomainUnit.builder()
                        .id(rootDomainUnitId)
                        .domainId(id)
                        .name("root")
                        .description("Root domain unit for domain " + reqBody.getName())
                        .parentDomainUnitId(null)
                        .ancestorDomainUnitIds(Collections.emptyList())
                        .owners(rootOwners)
                        .createdAt(now)
                        .createdBy(caller)
                        .lastUpdatedAt(now)
                        .lastUpdatedBy(caller)
                        .build();
                domainUnitTable.putItem(rootUnit);
            }

            return ResponseUtils.json(201, domain, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating domain: " + e.getMessage(), mapper);
        }
    }
}
