package com.example.handler.api.project;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetType;
import com.example.model.DataProduct;
import com.example.model.DataSource;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.SubscriptionRequestStatus;
import com.example.model.StatusEnums.SubscriptionStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionRequest;
import com.example.model.SubscriptionTarget;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteProject implements RouteHandler {

    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<SubscriptionTarget> subscriptionTargetTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<SubscriptionRequest> subscriptionRequestTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final ObjectMapper mapper;

    public DeleteProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            ObjectMapper mapper) {
        this(projectTable, environmentTable, envProfileTable, assetTable, dataSourceTable,
                subscriptionTargetTable, subscriptionTable, subscriptionRequestTable, null, null, null, null, null, null, mapper);
    }

    public DeleteProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(projectTable, environmentTable, envProfileTable, assetTable, dataSourceTable,
                subscriptionTargetTable, subscriptionTable, subscriptionRequestTable,
                membershipTable, userProfileTable, null, null, null, null, mapper);
    }

    public DeleteProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            ObjectMapper mapper) {
        this(projectTable, environmentTable, envProfileTable, assetTable, dataSourceTable,
                subscriptionTargetTable, subscriptionTable, subscriptionRequestTable,
                membershipTable, userProfileTable, formTypeTable, assetTypeTable, glossaryTable, null, mapper);
    }

    public DeleteProject(
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<DataProduct> dataProductTable,
            ObjectMapper mapper) {
        this.projectTable = projectTable;
        this.environmentTable = environmentTable;
        this.envProfileTable = envProfileTable;
        this.assetTable = assetTable;
        this.dataSourceTable = dataSourceTable;
        this.subscriptionTargetTable = subscriptionTargetTable;
        this.subscriptionTable = subscriptionTable;
        this.subscriptionRequestTable = subscriptionRequestTable;
        this.membershipTable = membershipTable;
        this.userProfileTable = userProfileTable;
        this.formTypeTable = formTypeTable;
        this.assetTypeTable = assetTypeTable;
        this.glossaryTable = glossaryTable;
        this.dataProductTable = dataProductTable;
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
            if (!identifier.matches(Constants.PROJECT_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid project identifier format.", mapper);
            }

            boolean skipDeletionCheck = false;
            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams != null && queryParams.containsKey("skipDeletionCheck")) {
                String skipVal = queryParams.get("skipDeletionCheck");
                if ("true".equalsIgnoreCase(skipVal)) {
                    skipDeletionCheck = true;
                } else if (skipVal != null && !"false".equalsIgnoreCase(skipVal)) {
                    return ResponseUtils.validationError("skipDeletionCheck must be a boolean value.", mapper);
                }
            }

            Project project = projectTable.getItem(Key.builder().partitionValue(identifier).build());

            if (project == null || !domainIdentifier.equals(project.getDomainId())) {
                return ResponseUtils.notFoundError("Project not found in this domain.", mapper);
            }

            String denied = AuthorizationUtils.checkProjectPermission(
                    request, domainIdentifier, identifier,
                    AuthorizationUtils.OWNER_ONLY, userProfileTable, membershipTable);
            if (denied != null) {
                return ResponseUtils.accessDeniedError(denied, mapper);
            }

            if (!skipDeletionCheck) {
                QueryEnhancedRequest byProject = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                        .limit(1)
                        .build();

                QueryEnhancedRequest allByProject = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                        .build();

                if (hasActiveSubscription(identifier, allByProject)) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while APPROVED subscriptions still exist. Cancel or revoke active subscriptions first or pass skipDeletionCheck=true.",
                            mapper);
                }

                if (hasPendingSubscriptionRequest(identifier, allByProject)) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while PENDING subscription requests still exist. Resolve pending requests first or pass skipDeletionCheck=true.",
                            mapper);
                }

                var targetPages = subscriptionTargetTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (targetPages.hasNext() && !targetPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while subscription targets still exist. Delete subscription targets first or pass skipDeletionCheck=true.",
                            mapper);
                }

                var dsPages = dataSourceTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (dsPages.hasNext() && !dsPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while data sources still exist. Delete data sources first or pass skipDeletionCheck=true.",
                            mapper);
                }

                var envPages = environmentTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (envPages.hasNext() && !envPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while environments still exist. Delete environments first or pass skipDeletionCheck=true.",
                            mapper);
                }

                var profilePages = envProfileTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                if (profilePages.hasNext() && !profilePages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while environment profiles still exist. Delete environment profiles first or pass skipDeletionCheck=true.",
                            mapper);
                }

                QueryEnhancedRequest assetsByProject = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                .partitionValue(identifier)
                                .sortValue(Constants.ASSET_REVISION_LATEST)
                                .build()))
                        .limit(1)
                        .build();
                var assetPages = assetTable.index(Constants.GSI_BY_PROJECT).query(assetsByProject).iterator();
                if (assetPages.hasNext() && !assetPages.next().items().isEmpty()) {
                    return ResponseUtils.conflictError(
                            "Project cannot be deleted while assets still exist. Delete assets first or pass skipDeletionCheck=true.",
                            mapper);
                }

                if (glossaryTable != null) {
                    var glossaryPages = glossaryTable.index(Constants.GSI_BY_PROJECT).query(byProject).iterator();
                    if (glossaryPages.hasNext() && !glossaryPages.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Project cannot be deleted while glossaries still exist. Delete glossaries first or pass skipDeletionCheck=true.",
                                mapper);
                    }
                }
                if (assetTypeTable != null) {
                    var atPages = assetTypeTable.index(Constants.GSI_BY_PROJECT).query(assetsByProject).iterator();
                    if (atPages.hasNext() && !atPages.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Project cannot be deleted while custom asset types still exist. Delete asset types first or pass skipDeletionCheck=true.",
                                mapper);
                    }
                }
                if (formTypeTable != null) {
                    var ftPages = formTypeTable.index(Constants.GSI_BY_PROJECT).query(assetsByProject).iterator();
                    if (ftPages.hasNext() && !ftPages.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Project cannot be deleted while custom form types still exist. Delete form types first or pass skipDeletionCheck=true.",
                                mapper);
                    }
                }
                if (dataProductTable != null) {
                    var dpPages = dataProductTable.index(Constants.GSI_BY_PROJECT).query(assetsByProject).iterator();
                    if (dpPages.hasNext() && !dpPages.next().items().isEmpty()) {
                        return ResponseUtils.conflictError(
                                "Project cannot be deleted while data products still exist. Delete data products first or pass skipDeletionCheck=true.",
                                mapper);
                    }
                }
            }

            // Clean up all ProjectMembership records for this project
            if (membershipTable != null) {
                QueryEnhancedRequest allMembers = QueryEnhancedRequest.builder()
                        .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(identifier).build()))
                        .build();
                for (var page : membershipTable.query(allMembers)) {
                    for (ProjectMembership member : page.items()) {
                        membershipTable.deleteItem(Key.builder()
                                .partitionValue(member.getProjectId())
                                .sortValue(member.getMemberKey())
                                .build());
                    }
                }
            }

            projectTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.empty(202);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting project: " + e.getMessage(), mapper);
        }
    }

    private boolean hasActiveSubscription(String projectId, QueryEnhancedRequest req) {
        for (var page : subscriptionTable.index(Constants.GSI_BY_OWNING_PROJECT).query(req)) {
            for (Subscription sub : page.items()) {
                if (sub.getStatus() == SubscriptionStatus.APPROVED) {
                    return true;
                }
            }
        }
        for (var page : subscriptionTable.index(Constants.GSI_BY_APPROVER_PROJECT).query(req)) {
            for (Subscription sub : page.items()) {
                if (sub.getStatus() == SubscriptionStatus.APPROVED) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasPendingSubscriptionRequest(String projectId, QueryEnhancedRequest req) {
        for (var page : subscriptionRequestTable.index(Constants.GSI_BY_REQUESTER_PROJECT).query(req)) {
            for (SubscriptionRequest subReq : page.items()) {
                if (subReq.getStatus() == SubscriptionRequestStatus.PENDING) {
                    return true;
                }
            }
        }
        for (var page : subscriptionRequestTable.index(Constants.GSI_BY_APPROVER_PROJECT).query(req)) {
            for (SubscriptionRequest subReq : page.items()) {
                if (subReq.getStatus() == SubscriptionRequestStatus.PENDING) {
                    return true;
                }
            }
        }
        return false;
    }
}
