package com.example.handler.api.glossary;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.api.RouteHandler;
import com.example.model.Asset;
import com.example.model.DataProduct;
import com.example.model.DataProduct.DataProductItem;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import com.example.model.GlossaryTerm.TermRelations;
import com.example.model.Project;
import com.example.model.ProjectMembership;
import com.example.model.StatusEnums.GlossaryTermStatus;
import com.example.model.UserProfile;
import com.example.utils.AuthorizationUtils;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Map;

public class DeleteGlossaryTerm implements RouteHandler {

    private final DynamoDbTable<GlossaryTerm> glossaryTermTable;
    private final DynamoDbTable<Glossary> glossaryTable;
    private final DynamoDbTable<Asset> assetTable;
    private final DynamoDbTable<Project> projectTable;
    private final DynamoDbTable<DataProduct> dataProductTable;
    private final DynamoDbTable<ProjectMembership> membershipTable;
    private final DynamoDbTable<UserProfile> userProfileTable;
    private final ObjectMapper mapper;

    public DeleteGlossaryTerm(
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(glossaryTermTable, glossaryTable, assetTable, null, null, membershipTable, userProfileTable, mapper);
    }

    public DeleteGlossaryTerm(
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this(glossaryTermTable, glossaryTable, assetTable, projectTable, null, membershipTable, userProfileTable, mapper);
    }

    public DeleteGlossaryTerm(
            DynamoDbTable<GlossaryTerm> glossaryTermTable,
            DynamoDbTable<Glossary> glossaryTable,
            DynamoDbTable<Asset> assetTable,
            DynamoDbTable<Project> projectTable,
            DynamoDbTable<DataProduct> dataProductTable,
            DynamoDbTable<ProjectMembership> membershipTable,
            DynamoDbTable<UserProfile> userProfileTable,
            ObjectMapper mapper) {
        this.glossaryTermTable = glossaryTermTable;
        this.glossaryTable = glossaryTable;
        this.assetTable = assetTable;
        this.projectTable = projectTable;
        this.dataProductTable = dataProductTable;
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
            if (!identifier.matches(Constants.GLOSSARY_TERM_ID_REGEX)) {
                return ResponseUtils.validationError("Invalid glossary term identifier format.", mapper);
            }

            GlossaryTerm existing = glossaryTermTable.getItem(Key.builder().partitionValue(identifier).build());
            if (existing == null || !domainIdentifier.equals(existing.getDomainId())) {
                return ResponseUtils.notFoundError("Glossary term not found in this domain.", mapper);
            }

            Glossary parentGlossary = glossaryTable.getItem(Key.builder().partitionValue(existing.getGlossaryId()).build());
            if (parentGlossary != null) {
                String denied = AuthorizationUtils.checkProjectPermission(
                        request, domainIdentifier, parentGlossary.getOwningProjectId(),
                        AuthorizationUtils.OWNER_OR_CONTRIBUTOR, userProfileTable, membershipTable);
                if (denied != null) {
                    return ResponseUtils.accessDeniedError(denied, mapper);
                }
            }

            // AWS DataZone invariant 1: term must be DISABLED before deletion
            if (existing.getStatus() != GlossaryTermStatus.DISABLED) {
                return ResponseUtils.conflictError(
                        "Glossary term must be DISABLED before it can be deleted. Current status: "
                                + existing.getStatus() + ".", mapper);
            }

            // AWS DataZone invariant 2: cannot delete term still associated with active Assets
            if (assetTable != null && isReferencedByAnyAsset(domainIdentifier, identifier)) {
                return ResponseUtils.conflictError(
                        "Cannot delete glossary term '" + identifier
                                + "' because it is still associated with one or more Assets.", mapper);
            }

            // AWS DataZone invariant 3: cannot delete term still associated with Projects
            if (projectTable != null && isReferencedByAnyProject(domainIdentifier, identifier)) {
                return ResponseUtils.conflictError(
                        "Cannot delete glossary term '" + identifier
                                + "' because it is still associated with one or more Projects.", mapper);
            }

            // AWS DataZone invariant 4: cannot delete term still linked by child/related GlossaryTerms
            if (isReferencedByOtherTerms(domainIdentifier, identifier)) {
                return ResponseUtils.conflictError(
                        "Cannot delete glossary term '" + identifier
                                + "' because other glossary terms still reference it via termRelations.", mapper);
            }

            // AWS DataZone invariant 5: cannot delete term still associated with DataProducts
            if (dataProductTable != null && isReferencedByAnyDataProduct(domainIdentifier, identifier)) {
                return ResponseUtils.conflictError(
                        "Cannot delete glossary term '" + identifier
                                + "' because it is still associated with one or more DataProducts.", mapper);
            }

            glossaryTermTable.deleteItem(Key.builder().partitionValue(identifier).build());
            return ResponseUtils.empty(204);
        } catch (Exception e) {
            return ResponseUtils.internalError("Error deleting glossary term: " + e.getMessage(), mapper);
        }
    }

    private boolean isReferencedByAnyAsset(String domainId, String termId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        for (var page : assetTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (Asset asset : page.items()) {
                if (asset.getGlossaryTerms() != null && asset.getGlossaryTerms().contains(termId)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isReferencedByAnyProject(String domainId, String termId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        for (var page : projectTable.index(Constants.GSI_BY_DOMAIN).query(req)) {
            for (Project project : page.items()) {
                if (project.getGlossaryTerms() != null && project.getGlossaryTerms().contains(termId)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isReferencedByOtherTerms(String domainId, String termId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(domainId).build()))
                .build();
        var domainIndex = glossaryTermTable.index(Constants.GSI_BY_DOMAIN);
        if (domainIndex == null) {
            return false;
        }
        var pages = domainIndex.query(req);
        if (pages == null) {
            return false;
        }
        for (var page : pages) {
            for (GlossaryTerm other : page.items()) {
                if (termId.equals(other.getId())) {
                    continue;
                }
                TermRelations rel = other.getTermRelations();
                if (rel == null) {
                    continue;
                }
                if ((rel.getIsA() != null && rel.getIsA().contains(termId))
                        || (rel.getClassifies() != null && rel.getClassifies().contains(termId))) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isReferencedByAnyDataProduct(String domainId, String termId) {
        QueryEnhancedRequest req = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(domainId)
                        .sortValue(Constants.ASSET_REVISION_LATEST)
                        .build()))
                .build();
        var idx = dataProductTable.index(Constants.GSI_BY_DOMAIN);
        if (idx == null) {
            return false;
        }
        var pages = idx.query(req);
        if (pages == null) {
            return false;
        }
        for (var page : pages) {
            for (DataProduct dp : page.items()) {
                if (dp.getGlossaryTerms() != null && dp.getGlossaryTerms().contains(termId)) {
                    return true;
                }
                if (dp.getItems() != null) {
                    for (DataProductItem item : dp.getItems()) {
                        if (item.getGlossaryTerms() != null && item.getGlossaryTerms().contains(termId)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }
}
