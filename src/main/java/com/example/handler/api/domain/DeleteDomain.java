package com.example.handler.api.domain;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.AssetFilter;
import com.example.model.AssetType;
import com.example.model.DataProduct;
import com.example.model.DataSource;
import com.example.model.DataSourceRun;
import com.example.model.Domain;
import com.example.model.DomainUnit;
import com.example.model.Environment;
import com.example.model.EnvironmentProfile;
import com.example.model.FormType;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.Notification;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.DomainStatus;
import com.example.model.Subscription;
import com.example.model.SubscriptionGrant;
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

public class DeleteDomain implements RouteHandler {

    private final DynamoDbTable<Domain> domainTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<EnvironmentProfile> envProfileTable;
    private final DynamoDbTable<Environment> environmentTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<DataSource> dataSourceTable;
    private final DynamoDbTable<DataSourceRun> dataSourceRunTable;
    private final DynamoDbTable<SubscriptionTarget> subscriptionTargetTable;
    private final DynamoDbTable<SubscriptionRequest> subscriptionRequestTable;
    private final DynamoDbTable<Subscription> subscriptionTable;
    private final DynamoDbTable<SubscriptionGrant> subscriptionGrantTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final DynamoDbTable<ProjectMembership> projectMembershipTable;
    private final DynamoDbTable<DomainUnit> domainUnitTable;
    private final DynamoDbTable<FormType> formTypeTable;
    private final DynamoDbTable<AssetType> assetTypeTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final DynamoDbTable<AssetFilter> assetFilterTable;
    private final DynamoDbTable<Notification> notificationTable;
    private final ObjectMapper mapper;

    public DeleteDomain(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            ObjectMapper mapper) {
        this(domainTable, projectTable, envProfileTable, environmentTable, assetTable,
                dataSourceTable, dataSourceRunTable, subscriptionTargetTable, subscriptionRequestTable,
                subscriptionTable, subscriptionGrantTable, userProfileTable, projectMembershipTable,
                domainUnitTable, formTypeTable, assetTypeTable, glossaryTable, glossaryTermTable,
                dataProductTable, assetFilterTable, null, mapper);
    }

    public DeleteDomain(
            DynamoDbTable<Domain> domainTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<EnvironmentProfile> envProfileTable,
            DynamoDbTable<Environment> environmentTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<DataSource> dataSourceTable,
            DynamoDbTable<DataSourceRun> dataSourceRunTable,
            DynamoDbTable<SubscriptionTarget> subscriptionTargetTable,
            DynamoDbTable<SubscriptionRequest> subscriptionRequestTable,
            DynamoDbTable<Subscription> subscriptionTable,
            DynamoDbTable<SubscriptionGrant> subscriptionGrantTable,
            DynamoDbTable<UserProfile> userProfileTable,
            DynamoDbTable<ProjectMembership> projectMembershipTable,
            DynamoDbTable<DomainUnit> domainUnitTable,
            DynamoDbTable<FormType> formTypeTable,
            DynamoDbTable<AssetType> assetTypeTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<AssetFilter> assetFilterTable,
            DynamoDbTable<Notification> notificationTable,
            ObjectMapper mapper) {
        this.domainTable = domainTable;
        this.projectTable = projectTable;
        this.envProfileTable = envProfileTable;
        this.environmentTable = environmentTable;
        this.assetTable = assetTable;
        this.dataSourceTable = dataSourceTable;
        this.dataSourceRunTable = dataSourceRunTable;
        this.subscriptionTargetTable = subscriptionTargetTable;
        this.subscriptionRequestTable = subscriptionRequestTable;
        this.subscriptionTable = subscriptionTable;
        this.subscriptionGrantTable = subscriptionGrantTable;
        this.userProfileTable = userProfileTable;
        this.projectMembershipTable = projectMembershipTable;
        this.domainUnitTable = domainUnitTable;
        this.formTypeTable = formTypeTable;
        this.assetTypeTable = assetTypeTable;
        this.glossaryTable = glossaryTable;
        this.glossaryTermTable = glossaryTermTable;
        this.dataProductTable = dataProductTable;
        this.assetFilterTable = assetFilterTable;
        this.notificationTable = notificationTable;
        this.mapper = mapper;
    }

    @Override
    public APIGatewayProxyResponseEvent handle(APIGatewayProxyRequestEvent request) {
        try {
            Map<String, String> pathParams = request.getPathParameters();
            String identifier = null;
            if (pathParams != null) {
                identifier = pathParams.get("domainIdentifier");
                if (identifier == null) {
                    identifier = pathParams.get("identifier");
                }
            }

            if (identifier == null || identifier.isBlank()) {
                return ResponseUtils.validationError("Missing identifier.", mapper);
            }
            if (!identifier.matches(Constants.DOMAIN_ID_RULE_REFERENCE)) {
                return ResponseUtils.validationError("Invalid identifier format.", mapper);
            }

            Map<String, String> queryParams = request.getQueryStringParameters();
            Boolean skipDeletionCheck = parseBooleanParam(queryParams, "skipDeletionCheck");
            Boolean cascadeDelete = parseBooleanParam(queryParams, "cascadeDelete");
            if (skipDeletionCheck == null || cascadeDelete == null) {
                return ResponseUtils.validationError("skipDeletionCheck and cascadeDelete must be boolean values.", mapper);
            }
            if (skipDeletionCheck && cascadeDelete) {
                return ResponseUtils.validationError("skipDeletionCheck and cascadeDelete cannot both be true.", mapper);
            }

            Domain existing = domainTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null) {
                return ResponseUtils.notFoundError("Domain not found.", mapper);
            }

            if (existing.getRootDomainUnitId() != null) {
                DomainUnit rootUnit = domainUnitTable.getItem(
                        Key.builder().partitionValue(existing.getRootDomainUnitId()).build());
                String denied = AuthorizationUtils.checkDomainUnitOwnerPermission(
                        request, identifier, rootUnit, domainUnitTable, userProfileTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            if (!skipDeletionCheck) {
                QueryConditional byDomain = QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(identifier).build()
                );

                if (cascadeDelete) {
                    QueryEnhancedRequest allInDomain = QueryEnhancedRequest.builder()
                            .queryConditional(byDomain)
                            .build();
                    // Delete in dependency order:
                    // SubscriptionGrants -> Subscriptions -> SubscriptionRequests -> SubscriptionTargets ->
                    // DataSourceRuns -> DataSources -> Assets (all revisions) ->
                    // Environments -> EnvironmentProfiles -> Projects -> Domain
                    for (var page : subscriptionGrantTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (SubscriptionGrant grant : page.items()) {
                            subscriptionGrantTable.deleteItem(Key.builder().partitionValue(grant.getId()).build());
                        }
                    }
                    for (var page : subscriptionTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Subscription sub : page.items()) {
                            subscriptionTable.deleteItem(Key.builder().partitionValue(sub.getId()).build());
                        }
                    }
                    for (var page : subscriptionRequestTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (SubscriptionRequest req : page.items()) {
                            subscriptionRequestTable.deleteItem(Key.builder().partitionValue(req.getId()).build());
                        }
                    }
                    for (var page : subscriptionTargetTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (SubscriptionTarget target : page.items()) {
                            subscriptionTargetTable.deleteItem(Key.builder().partitionValue(target.getId()).build());
                        }
                    }
                    for (var page : dataSourceRunTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (DataSourceRun run : page.items()) {
                            dataSourceRunTable.deleteItem(Key.builder().partitionValue(run.getId()).build());
                        }
                    }
                    for (var page : dataSourceTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (DataSource ds : page.items()) {
                            dataSourceTable.deleteItem(Key.builder().partitionValue(ds.getId()).build());
                        }
                    }
                    for (var page : dataProductTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (DataProduct dp : page.items()) {
                            dataProductTable.deleteItem(Key.builder()
                                    .partitionValue(dp.getId())
                                    .sortValue(dp.getRevisionKey())
                                    .build());
                        }
                    }
                    for (var page : assetFilterTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (AssetFilter filter : page.items()) {
                            assetFilterTable.deleteItem(Key.builder().partitionValue(filter.getId()).build());
                        }
                    }
                    for (var page : assetTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Asset asset : page.items()) {
                            assetTable.deleteItem(Key.builder()
                                    .partitionValue(asset.getId())
                                    .sortValue(asset.getRevisionKey())
                                    .build());
                        }
                    }
                    for (var page : glossaryTermTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (GlossaryTerm term : page.items()) {
                            glossaryTermTable.deleteItem(Key.builder().partitionValue(term.getId()).build());
                        }
                    }
                    for (var page : glossaryTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Glossary glossary : page.items()) {
                            glossaryTable.deleteItem(Key.builder().partitionValue(glossary.getId()).build());
                        }
                    }
                    for (var page : assetTypeTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (AssetType at : page.items()) {
                            assetTypeTable.deleteItem(Key.builder()
                                    .partitionValue(at.getTypeKey())
                                    .sortValue(at.getRevisionKey())
                                    .build());
                        }
                    }
                    for (var page : formTypeTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (FormType ft : page.items()) {
                            formTypeTable.deleteItem(Key.builder()
                                    .partitionValue(ft.getTypeKey())
                                    .sortValue(ft.getRevisionKey())
                                    .build());
                        }
                    }
                    for (var page : environmentTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Environment env : page.items()) {
                            environmentTable.deleteItem(Key.builder().partitionValue(env.getId()).build());
                        }
                    }
                    for (var page : envProfileTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (EnvironmentProfile profile : page.items()) {
                            envProfileTable.deleteItem(Key.builder().partitionValue(profile.getId()).build());
                        }
                    }
                    for (var page : projectMembershipTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (ProjectMembership member : page.items()) {
                            projectMembershipTable.deleteItem(Key.builder()
                                    .partitionValue(member.getProjectId())
                                    .sortValue(member.getMemberKey())
                                    .build());
                        }
                    }
                    for (var page : projectTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (Project project : page.items()) {
                            projectTable.deleteItem(Key.builder().partitionValue(project.getId()).build());
                        }
                    }
                    for (var page : domainUnitTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (DomainUnit unit : page.items()) {
                            domainUnitTable.deleteItem(Key.builder().partitionValue(unit.getId()).build());
                        }
                    }
                    for (var page : userProfileTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                        for (UserProfile profile : page.items()) {
                            userProfileTable.deleteItem(Key.builder().partitionValue(profile.getId()).build());
                        }
                    }
                    if (notificationTable != null) {
                        for (var page : notificationTable.index(Constants.GSI_BY_DOMAIN).query(allInDomain)) {
                            for (Notification notification : page.items()) {
                                notificationTable.deleteItem(Key.builder().partitionValue(notification.getId()).build());
                            }
                        }
                    }
                } else {
                    QueryEnhancedRequest checkOne = QueryEnhancedRequest.builder()
                            .queryConditional(byDomain)
                            .limit(1)
                            .build();

                    if (hasAny(subscriptionGrantTable, checkOne)) {
                        return conflict("subscription grants");
                    }
                    if (hasAny(subscriptionTable, checkOne)) {
                        return conflict("subscriptions");
                    }
                    if (hasAny(subscriptionRequestTable, checkOne)) {
                        return conflict("subscription requests");
                    }
                    if (hasAny(subscriptionTargetTable, checkOne)) {
                        return conflict("subscription targets");
                    }
                    if (hasAny(dataSourceTable, checkOne)) {
                        return conflict("data sources");
                    }

                    QueryEnhancedRequest checkOneAsset = QueryEnhancedRequest.builder()
                            .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                                    .partitionValue(identifier)
                                    .sortValue(Constants.ASSET_REVISION_LATEST)
                                    .build()))
                            .limit(1)
                            .build();
                    if (hasAny(assetTable, checkOneAsset)) {
                        return conflict("assets");
                    }
                    if (hasAny(dataProductTable, checkOneAsset)) {
                        return conflict("data products");
                    }
                    if (hasAny(assetFilterTable, checkOne)) {
                        return conflict("asset filters");
                    }
                    if (hasAny(glossaryTermTable, checkOne)) {
                        return conflict("glossary terms");
                    }
                    if (hasAny(glossaryTable, checkOne)) {
                        return conflict("glossaries");
                    }
                    if (hasAny(assetTypeTable, checkOneAsset)) {
                        return conflict("asset types");
                    }
                    if (hasAny(formTypeTable, checkOneAsset)) {
                        return conflict("form types");
                    }
                    if (hasAny(environmentTable, checkOne)) {
                        return conflict("environments");
                    }
                    if (hasAny(envProfileTable, checkOne)) {
                        return conflict("environment profiles");
                    }
                    if (hasAny(projectTable, checkOne)) {
                        return conflict("projects");
                    }
                    if (hasNonRootDomainUnits(identifier, existing.getRootDomainUnitId())) {
                        return conflict("child domain units");
                    }
                    // Auto-clean the system-created root DomainUnit and domain UserProfiles when deleting an empty domain
                    if (existing.getRootDomainUnitId() != null) {
                        domainUnitTable.deleteItem(Key.builder().partitionValue(existing.getRootDomainUnitId()).build());
                    }
                    QueryEnhancedRequest allUsersInDomain = QueryEnhancedRequest.builder()
                            .queryConditional(byDomain)
                            .build();
                    for (var page : userProfileTable.index(Constants.GSI_BY_DOMAIN).query(allUsersInDomain)) {
                        for (UserProfile profile : page.items()) {
                            userProfileTable.deleteItem(Key.builder().partitionValue(profile.getId()).build());
                        }
                    }
                    if (notificationTable != null) {
                        for (var page : notificationTable.index(Constants.GSI_BY_DOMAIN).query(allUsersInDomain)) {
                            for (Notification notification : page.items()) {
                                notificationTable.deleteItem(Key.builder().partitionValue(notification.getId()).build());
                            }
                        }
                    }
                }
            }

            domainTable.deleteItem(Key.builder().partitionValue(identifier).build());

            return ResponseUtils.json(202, Map.of("status", DomainStatus.DELETING.name()), mapper);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting domain: " + e.getMessage(), mapper);
        }
    }

    private boolean hasNonRootDomainUnits(String domainId, String rootDomainUnitId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        for (var page : domainUnitTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (DomainUnit unit : page.items()) {
                if (rootDomainUnitId == null || !rootDomainUnitId.equals(unit.getId())) {
                    return true;
                }
            }
        }
        return false;
    }

    private <T> boolean hasAny(DynamoDbTable<T> table, QueryEnhancedRequest req) {
        var iter = table.index(Constants.GSI_BY_DOMAIN).query(req).iterator();
        return iter.hasNext() && !iter.next().items().isEmpty();
    }

    private APIGatewayProxyResponseEvent conflict(String resourceLabel) {
        return ResponseUtils.conflictError(
                "Domain cannot be deleted while " + resourceLabel
                        + " still exist. Delete child resources first or pass skipDeletionCheck=true / cascadeDelete=true.",
                mapper);
    }

    private Boolean parseBooleanParam(Map<String, String> queryParams, String name) {
        if (queryParams == null || !queryParams.containsKey(name) || queryParams.get(name) == null) {
            return Boolean.FALSE;
        }
        String val = queryParams.get(name);
        if ("true".equalsIgnoreCase(val)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(val)) {
            return Boolean.FALSE;
        }
        return null;
    }
}
