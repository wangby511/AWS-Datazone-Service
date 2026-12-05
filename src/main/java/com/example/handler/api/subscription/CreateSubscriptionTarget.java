package com.example.handler.api.subscription;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.dto.CreateSubscriptionTargetRequest;
import com.example.handler.api.RouteHandler;
import com.example.model.Domain;
import com.example.model.Environment;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.StatusEnums.EnvironmentStatus;
import com.example.model.StatusEnums.SubscriptionGrantCreationMode;
import com.example.model.SubscriptionTarget;
import com.example.model.SubscriptionTargetForm;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.CallerContextUtils;
import com.example.utils.IdUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.time.Instant;
import java.util.Map;

public class CreateSubscriptionTarget implements RouteHandler {

    private final DynamoDbTable<SubscriptionTarget> targetTable;
    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public CreateSubscriptionTarget(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Environment> environmentTable,
            ObjectMapper mapper) {
        this(targetTable, domainTable, environmentTable, null, null, mapper);
    }

    public CreateSubscriptionTarget(
            DynamoDbTable<SubscriptionTarget> targetTable,
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.targetTable = targetTable;
        this.domainTable = domainTable;
        this.environmentTable = environmentTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String domainIdentifier = (pathParams != null) ? pathParams.get("domainIdentifier") : null;
            String environmentIdentifier = resolveEnvId(pathParams);

            if (domainIdentifier == null || domainIdentifier.isBlank()
                    || environmentIdentifier == null || environmentIdentifier.isBlank()) {
                return ResponseUtils.validationError("Missing ID parameters.", mapper);
            }
            if (!domainIdentifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid domainIdentifier format.", mapper);
            }
            if (!environmentIdentifier.matches(Constants.ENVIRONMENT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid environmentIdentifier format.", mapper);
            }
            if (request.getBody() == null || request.getBody().isBlank()) {
                return ResponseUtils.validationError("Request body is required.", mapper);
            }

            CreateSubscriptionTargetRequest reqBody;
            try {
                reqBody = mapper.readValue(request.getBody(), CreateSubscriptionTargetRequest.class);
            } catch (JsonProcessingException e) {
                return ResponseUtils.validationError("Invalid JSON request body.", mapper);
            }

            if (reqBody.getName() == null || reqBody.getName().isBlank()) {
                return ResponseUtils.validationError("Missing subscription target name.", mapper);
            }
            if (reqBody.getType() == null || reqBody.getType().isBlank()) {
                return ResponseUtils.validationError("Missing subscription target type.", mapper);
            }
            if (reqBody.getApplicableAssetTypes() == null || reqBody.getApplicableAssetTypes().isEmpty()) {
                return ResponseUtils.validationError("applicableAssetTypes must not be empty.", mapper);
            }
            if (reqBody.getAuthorizedPrincipals() == null || reqBody.getAuthorizedPrincipals().isEmpty()) {
                return ResponseUtils.validationError("authorizedPrincipals must not be empty.", mapper);
            }
            if (reqBody.getManageAccessRole() == null || !reqBody.getManageAccessRole().matches(Constants.IAM_ROLE_ARN_REGEX)) {
                return ResponseUtils.validationError("Invalid or missing manageAccessRole.", mapper);
            }
            if (reqBody.getSubscriptionTargetConfig() == null || reqBody.getSubscriptionTargetConfig().isEmpty()) {
                return ResponseUtils.validationError("subscriptionTargetConfig must not be empty.", mapper);
            }
            for (SubscriptionTargetForm form : reqBody.getSubscriptionTargetConfig()) {
                if (form.getFormName() == null || form.getFormName().isBlank() || form.getContent() == null) {
                    return ResponseUtils.validationError(
                            "Each subscriptionTargetConfig entry requires non-blank formName and content.", mapper);
                }
            }

            SubscriptionGrantCreationMode mode = SubscriptionGrantCreationMode.AUTOMATIC;
            if (reqBody.getSubscriptionGrantCreationMode() != null && !reqBody.getSubscriptionGrantCreationMode().isBlank()) {
                try {
                    mode = SubscriptionGrantCreationMode.valueOf(reqBody.getSubscriptionGrantCreationMode());
                } catch (IllegalArgumentException e) {
                    return ResponseUtils.validationError("Invalid subscriptionGrantCreationMode: AUTOMATIC or MANUAL.", mapper);
                }
            }

            Domain domain = domainTable.getItem(Key.builder().partitionValue(domainIdentifier).build());
            if (domain == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }
            if (domain.getStatus() != DomainStatus.AVAILABLE) {
                return ResponseUtils.conflictError(
                        "Cannot create subscription target when domain status is " + domain.getStatus() + ".", mapper);
            }

            Environment env = environmentTable.getItem(Key.builder().partitionValue(environmentIdentifier).build());
            if (env == null || !domainIdentifier.equals(env.getDomainId())) {
                return ResponseUtils.notFoundError("Environment not found in this domain.", mapper);
            }
            if (env.getStatus() != EnvironmentStatus.ACTIVE) {
                return ResponseUtils.conflictError(
                        "Cannot create subscription target when environment status is " + env.getStatus() + ".", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, env.getProjectId(),
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (targetNameExistsInEnvironment(environmentIdentifier, reqBody.getName())) {
                return ResponseUtils.conflictError(
                        "A subscription target with name '" + reqBody.getName() + "' already exists in this environment.", mapper);
            }

            String now = Instant.now().toString();
            String provider = (reqBody.getProvider() != null && !reqBody.getProvider().isBlank())
                    ? reqBody.getProvider()
                    : Constants.DEFAULT_ENVIRONMENT_PROVIDER;

            SubscriptionTarget target = SubscriptionTarget.builder()
                    .id(IdUtils.generateSubscriptionTargetId())
                    .domainId(domainIdentifier)
                    .projectId(env.getProjectId())
                    .environmentId(environmentIdentifier)
                    .name(reqBody.getName())
                    .type(reqBody.getType())
                    .provider(provider)
                    .manageAccessRole(reqBody.getManageAccessRole())
                    .applicableAssetTypes(reqBody.getApplicableAssetTypes())
                    .authorizedPrincipals(reqBody.getAuthorizedPrincipals())
                    .subscriptionGrantCreationMode(mode)
                    .subscriptionTargetConfig(reqBody.getSubscriptionTargetConfig())
                    .createdAt(now)
                    .createdBy("SYSTEM")
                    .updatedAt(now)
                    .build();

            targetTable.putItem(target);

            return ResponseUtils.json(201, target, mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error creating subscription target: " + e.getMessage(), mapper);
        }
    }

    static String resolveEnvId(Map<String, String> pathParams) {
        if (pathParams == null) {
            return null;
        }
        String envId = pathParams.get("environmentIdentifier");
        return envId != null ? envId : pathParams.get("identifier");
    }

    private boolean targetNameExistsInEnvironment(String environmentId, String name) {
        QueryEnhancedRequest queryReq = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(environmentId).build()))
                .filterExpression(Expression.builder()
                        .expression("#n = :nameVal")
                        .expressionNames(Map.of("#n", "name"))
                        .expressionValues(Map.of(":nameVal", AttributeValue.builder().s(name).build()))
                        .build())
                .build();
        for (var page : targetTable.index(Constants.GSI_BY_ENVIRONMENT).query(queryReq)) {
            if (!page.items().isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
