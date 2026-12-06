package com.example.handler.api.governance;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.handler.api.asset.CreateAsset;
import com.example.handler.api.asset.SearchAssets;
import com.example.handler.api.assettype.CreateAssetType;
import com.example.handler.api.assettype.DeleteAssetType;
import com.example.handler.api.assettype.GetAssetType;
import com.example.handler.api.assettype.SearchTypes;
import com.example.handler.api.formtype.CreateFormType;
import com.example.handler.api.formtype.DeleteFormType;
import com.example.handler.api.formtype.GetFormType;
import com.example.handler.api.glossary.*;
import com.example.model.*;
import com.example.model.AssetType.FormEntryOutput;
import com.example.model.FormType.FormTypeModel;
import com.example.model.StatusEnums.*;
import com.example.utils.IdUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.pagination.sync.SdkIterable;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CatalogGovernanceHandlersTest {

    @Mock
    private DynamoDbTable<Domain> mockDomainTable;
    @Mock
    private DynamoDbTable<Project> mockProjectTable;
    @Mock
    private DynamoDbIndex<Project> mockProjectDomainIndex;
    @Mock
    private DynamoDbTable<ProjectMembership> mockMembershipTable;
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbTable<FormType> mockFormTypeTable;
    @Mock
    private DynamoDbIndex<FormType> mockFormTypeDomainIndex;
    @Mock
    private DynamoDbTable<AssetType> mockAssetTypeTable;
    @Mock
    private DynamoDbIndex<AssetType> mockAssetTypeDomainIndex;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetDomainIndex;
    @Mock
    private DynamoDbTable<Glossary> mockGlossaryTable;
    @Mock
    private DynamoDbIndex<Glossary> mockGlossaryDomainIndex;
    @Mock
    private DynamoDbIndex<Glossary> mockGlossaryProjectIndex;
    @Mock
    private DynamoDbTable<GlossaryTerm> mockGlossaryTermTable;
    @Mock
    private DynamoDbIndex<GlossaryTerm> mockGlossaryTermDomainIndex;
    @Mock
    private DynamoDbIndex<GlossaryTerm> mockGlossaryTermGlossaryIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String OTHER_PROJECT_ID = "proj-9999999999999999999999999999999";
    private static final String OUTSIDER_ID = "usr-outsider-12345678901234567890123";

    private static final String SAMPLE_SMITHY =
            "structure DataQualityForm {\n"
                    + "  @required\n"
                    + "  @amazon.datazone#searchable(modes: [\"LEXICAL\"])\n"
                    + "  ownerEmail: String\n"
                    + "  @required\n"
                    + "  retentionDays: Integer\n"
                    + "  isPii: Boolean\n"
                    + "}";

    @Test
    @SuppressWarnings("unchecked")
    void testFormTypeSmithyParsingRevisioningAndDeletionGuards() throws Exception {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        CreateFormType createFormType = new CreateFormType(
                mockFormTypeTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable, mapper);

        // 1. Malformed Smithy DSL -> 400
        String badBody = mapper.writeValueAsString(Map.of(
                "name", "DataQualityForm",
                "owningProjectIdentifier", PROJECT_ID,
                "model", Map.of("smithy", "not a valid smithy structure")));
        assertEquals(400, createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(badBody)).getStatusCode());

        // 2. Structure name mismatch -> 400
        String mismatchBody = mapper.writeValueAsString(Map.of(
                "name", "WrongName",
                "owningProjectIdentifier", PROJECT_ID,
                "model", Map.of("smithy", SAMPLE_SMITHY)));
        assertEquals(400, createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(mismatchBody)).getStatusCode());

        // 3. Valid creation -> 201 (revision 1)
        String validBody = mapper.writeValueAsString(Map.of(
                "name", "DataQualityForm",
                "description", "Quality metadata",
                "owningProjectIdentifier", PROJECT_ID,
                "model", Map.of("smithy", SAMPLE_SMITHY)));
        APIGatewayProxyResponseEvent rev1Resp = createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(validBody));
        assertEquals(201, rev1Resp.getStatusCode());
        assertTrue(rev1Resp.getBody().contains("\"revision\":\"1\""));

        ArgumentCaptor<FormType> ftCap = ArgumentCaptor.forClass(FormType.class);
        verify(mockFormTypeTable, times(2)).putItem(ftCap.capture());
        FormType rev1Latest = ftCap.getAllValues().get(1);

        // 4. Updating same name under same project increments revision -> "2"
        when(mockFormTypeTable.getItem(Key.builder()
                .partitionValue(IdUtils.buildTypeKey(DOMAIN_ID, "DataQualityForm"))
                .sortValue(Constants.ASSET_REVISION_LATEST)
                .build())).thenReturn(rev1Latest);
        APIGatewayProxyResponseEvent rev2Resp = createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(validBody));
        assertEquals(201, rev2Resp.getStatusCode());
        assertTrue(rev2Resp.getBody().contains("\"revision\":\"2\""));

        // 5. Cross-project name collision -> 409
        when(mockProjectTable.getItem(Key.builder().partitionValue(OTHER_PROJECT_ID).build()))
                .thenReturn(Project.builder().id(OTHER_PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        String otherProjBody = mapper.writeValueAsString(Map.of(
                "name", "DataQualityForm",
                "owningProjectIdentifier", OTHER_PROJECT_ID,
                "model", Map.of("smithy", SAMPLE_SMITHY)));
        assertEquals(409, createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(otherProjBody)).getStatusCode());

        // 6. GetFormType retrieves managed amazon.datazone.* type without DB row
        GetFormType getFormType = new GetFormType(mockFormTypeTable, mapper);
        APIGatewayProxyResponseEvent managedGet = getFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "formTypeIdentifier", "amazon.datazone.GlueTableFormType")));
        assertEquals(200, managedGet.getStatusCode());
        assertTrue(managedGet.getBody().contains("GlueTableFormType"));

        // 7. DeleteFormType blocked (409) when referenced by an AssetType
        when(mockAssetTypeTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetTypeDomainIndex);
        SdkIterable<Page<AssetType>> atPages = mock(SdkIterable.class);
        when(mockAssetTypeDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(atPages);
        AssetType referencingAt = AssetType.builder()
                .name("QualityTableAssetType")
                .domainId(DOMAIN_ID)
                .formsOutput(Map.of("qualityForm", FormEntryOutput.builder()
                        .typeName("DataQualityForm").typeRevision("1").required(true).build()))
                .build();
        when(atPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(referencingAt))).iterator());

        DeleteFormType deleteFormType = new DeleteFormType(
                mockFormTypeTable, mockAssetTypeTable, mockAssetTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(409, deleteFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "formTypeIdentifier", "DataQualityForm"))).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testAssetTypeSearchTypesAndRealtimeAssetFormSchemaEnforcement() throws Exception {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        String formTypeKey = IdUtils.buildTypeKey(DOMAIN_ID, "DataQualityForm");
        FormType enabledFt = FormType.builder()
                .typeKey(formTypeKey).revisionKey(Constants.ASSET_REVISION_LATEST)
                .name("DataQualityForm").revision("1").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID)
                .status(FormTypeStatus.ENABLED)
                .model(FormTypeModel.builder().smithy(SAMPLE_SMITHY).build())
                .build();
        FormType disabledFt = enabledFt.toBuilder().status(FormTypeStatus.DISABLED).build();

        // 1. CreateAssetType rejects DISABLED FormType -> 409
        when(mockFormTypeTable.getItem(Key.builder().partitionValue(formTypeKey).sortValue("REV#1").build()))
                .thenReturn(disabledFt);
        CreateAssetType createAt = new CreateAssetType(
                mockAssetTypeTable, mockFormTypeTable, mockDomainTable, mockProjectTable,
                mockMembershipTable, mockUserProfileTable, mapper);
        String atReqBody = mapper.writeValueAsString(Map.of(
                "name", "QualityTableType",
                "owningProjectIdentifier", PROJECT_ID,
                "formsInput", Map.of("qualityForm", Map.of(
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "1",
                        "required", true))));
        assertEquals(409, createAt.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(atReqBody)).getStatusCode());

        // 2. Enable FormType -> CreateAssetType succeeds (201)
        when(mockFormTypeTable.getItem(Key.builder().partitionValue(formTypeKey).sortValue("REV#1").build()))
                .thenReturn(enabledFt);
        APIGatewayProxyResponseEvent atResp = createAt.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(atReqBody));
        assertEquals(201, atResp.getStatusCode());

        AssetType qualityAssetType = AssetType.builder()
                .typeKey(IdUtils.buildTypeKey(DOMAIN_ID, "QualityTableType"))
                .revisionKey(Constants.ASSET_REVISION_LATEST)
                .name("QualityTableType").revision("1").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID)
                .formsOutput(Map.of("qualityForm", FormEntryOutput.builder()
                        .typeName("DataQualityForm").typeRevision("1").required(true).build()))
                .build();
        when(mockAssetTypeTable.getItem(Key.builder()
                .partitionValue(IdUtils.buildTypeKey(DOMAIN_ID, "QualityTableType"))
                .sortValue("REV#1").build())).thenReturn(qualityAssetType);
        when(mockAssetTypeTable.getItem(Key.builder()
                .partitionValue(IdUtils.buildTypeKey(DOMAIN_ID, "QualityTableType"))
                .sortValue(Constants.ASSET_REVISION_LATEST).build())).thenReturn(qualityAssetType);

        // 3. CreateAsset real-time schema enforcement
        CreateAsset createAsset = new CreateAsset(
                mockAssetTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable,
                mockAssetTypeTable, mockFormTypeTable, mockGlossaryTermTable, mapper);

        // 3a. Missing required form 'qualityForm' -> 400
        String missingFormBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "typeRevision", "1"));
        APIGatewayProxyResponseEvent missingFormResp = createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(missingFormBody));
        assertEquals(400, missingFormResp.getStatusCode());
        assertTrue(missingFormResp.getBody().contains("qualityForm"));

        // 3b. Missing @required field 'retentionDays' inside form JSON -> 400
        String missingFieldBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "typeRevision", "1",
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "1",
                        "content", "{\"ownerEmail\":\"data@example.com\"}"))));
        APIGatewayProxyResponseEvent missingFieldResp = createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(missingFieldBody));
        assertEquals(400, missingFieldResp.getStatusCode());
        assertTrue(missingFieldResp.getBody().contains("retentionDays"));

        // 3c. Wrong field type (string instead of Integer) -> 400
        String wrongTypeBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "typeRevision", "1",
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "1",
                        "content", "{\"ownerEmail\":\"data@example.com\",\"retentionDays\":\"thirty\"}"))));
        assertEquals(400, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(wrongTypeBody)).getStatusCode());

        // 3d. Undeclared extra field -> 400
        String extraFieldBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "typeRevision", "1",
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "1",
                        "content", "{\"ownerEmail\":\"data@example.com\",\"retentionDays\":30,\"unknownCol\":1}"))));
        assertEquals(400, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(extraFieldBody)).getStatusCode());

        // 3e. DISABLED GlossaryTerm -> 409
        when(mockGlossaryTermTable.getItem(Key.builder().partitionValue("gt-disabled").build()))
                .thenReturn(GlossaryTerm.builder().id("gt-disabled").domainId(DOMAIN_ID).status(GlossaryTermStatus.DISABLED).build());
        String disabledTermBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "typeRevision", "1",
                "glossaryTerms", List.of("gt-disabled"),
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "1",
                        "content", "{\"ownerEmail\":\"data@example.com\",\"retentionDays\":30,\"isPii\":true}"))));
        assertEquals(409, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(disabledTermBody)).getStatusCode());

        // 3f. Valid AssetType + valid Form JSON + ENABLED GlossaryTerm -> 201!
        when(mockGlossaryTermTable.getItem(Key.builder().partitionValue("gt-pii").build()))
                .thenReturn(GlossaryTerm.builder().id("gt-pii").domainId(DOMAIN_ID).status(GlossaryTermStatus.ENABLED).build());
        String validAssetBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "typeRevision", "1",
                "glossaryTerms", List.of("gt-pii"),
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "1",
                        "content", "{\"ownerEmail\":\"data@example.com\",\"retentionDays\":30,\"isPii\":true}"))));
        assertEquals(201, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(validAssetBody)).getStatusCode());

        // 4. SearchTypes: managed=true returns built-in AWS GlueTableAssetType; managed=false returns custom AssetType
        SearchTypes searchTypes = new SearchTypes(mockAssetTypeTable, mockFormTypeTable, mockDomainTable, mapper);
        APIGatewayProxyResponseEvent managedSearch = searchTypes.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchScope\":\"ASSET_TYPE\",\"managed\":true,\"searchText\":\"Glue\"}"));
        assertEquals(200, managedSearch.getStatusCode());
        assertTrue(managedSearch.getBody().contains("amazon.datazone.GlueTableAssetType"));

        when(mockAssetTypeTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetTypeDomainIndex);
        SdkIterable<Page<AssetType>> customAtPages = mock(SdkIterable.class);
        when(mockAssetTypeDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(customAtPages);
        when(customAtPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(qualityAssetType))).iterator());
        APIGatewayProxyResponseEvent customSearch = searchTypes.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchScope\":\"ASSET_TYPE\",\"managed\":false,\"searchText\":\"Quality\"}"));
        assertEquals(200, customSearch.getStatusCode());
        assertTrue(customSearch.getBody().contains("QualityTableType"));

        // 5. DeleteAssetType blocked (409) when assigned to an Asset; GetAssetType managed fallback works
        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetDomainIndex);
        SdkIterable<Page<Asset>> assetPages = mock(SdkIterable.class);
        when(mockAssetDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(assetPages);
        when(assetPages.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                Asset.builder().id("a-1").domainId(DOMAIN_ID).typeIdentifier("QualityTableType").build()))).iterator());
        DeleteAssetType deleteAt = new DeleteAssetType(
                mockAssetTypeTable, mockAssetTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(409, deleteAt.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "QualityTableType"))).getStatusCode());

        GetAssetType getAt = new GetAssetType(mockAssetTypeTable, mapper);
        assertEquals(200, getAt.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "amazon.datazone.GlueTableAssetType"))).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testGlossaryAndGlossaryTermLifecycleGuardsAndSearch() {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        // 1. RBAC blocks non-member outsider on CreateGlossary -> 403
        when(mockUserProfileTable.getItem(Key.builder().partitionValue(OUTSIDER_ID).build()))
                .thenReturn(UserProfile.builder().id(OUTSIDER_ID).domainId(DOMAIN_ID).status(UserProfileStatus.ASSIGNED).build());
        when(mockMembershipTable.getItem(any(Key.class))).thenReturn(null);

        CreateGlossary createGlossary = new CreateGlossary(
                mockGlossaryTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(403, createGlossary.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withHeaders(Map.of(Constants.CALLER_USER_HEADER, OUTSIDER_ID))
                .withBody(String.format("{\"name\":\"Finance\",\"owningProjectIdentifier\":\"%s\"}", PROJECT_ID))).getStatusCode());

        // 2. CreateGlossary succeeds (201)
        when(mockGlossaryTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockGlossaryDomainIndex);
        SdkIterable<Page<Glossary>> noGlossaries = mock(SdkIterable.class);
        when(mockGlossaryDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noGlossaries);
        when(noGlossaries.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Glossary>emptyList())).iterator());

        APIGatewayProxyResponseEvent gResp = createGlossary.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"name\":\"Finance\",\"description\":\"Financial KPIs\",\"owningProjectIdentifier\":\"%s\"}", PROJECT_ID)));
        assertEquals(201, gResp.getStatusCode());

        ArgumentCaptor<Glossary> gCap = ArgumentCaptor.forClass(Glossary.class);
        verify(mockGlossaryTable).putItem(gCap.capture());
        Glossary glossary = gCap.getValue();
        assertEquals(GlossaryStatus.ENABLED, glossary.getStatus());

        // 3. CreateGlossaryTerm validates termRelations target existence (404 when missing)
        when(mockGlossaryTable.getItem(Key.builder().partitionValue(glossary.getId()).build())).thenReturn(glossary);
        when(mockGlossaryTermTable.index(Constants.GSI_BY_GLOSSARY)).thenReturn(mockGlossaryTermGlossaryIndex);
        SdkIterable<Page<GlossaryTerm>> noTerms = mock(SdkIterable.class);
        when(mockGlossaryTermGlossaryIndex.query(any(QueryEnhancedRequest.class))).thenReturn(noTerms);
        when(noTerms.iterator()).thenReturn(
                Collections.singletonList(Page.create(Collections.<GlossaryTerm>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<GlossaryTerm>emptyList())).iterator());

        CreateGlossaryTerm createTerm = new CreateGlossaryTerm(
                mockGlossaryTermTable, mockGlossaryTable, mockDomainTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(404, createTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"glossaryIdentifier\":\"%s\",\"name\":\"ARR\",\"termRelations\":{\"isA\":[\"missing-term\"]}}",
                        glossary.getId()))).getStatusCode());

        // 4. CreateGlossaryTerm succeeds (201)
        APIGatewayProxyResponseEvent tResp = createTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"glossaryIdentifier\":\"%s\",\"name\":\"ARR\",\"shortDescription\":\"Annual Recurring Revenue\"}",
                        glossary.getId())));
        assertEquals(201, tResp.getStatusCode());
        ArgumentCaptor<GlossaryTerm> tCap = ArgumentCaptor.forClass(GlossaryTerm.class);
        verify(mockGlossaryTermTable).putItem(tCap.capture());
        GlossaryTerm term = tCap.getValue();

        // 5. UpdateGlossaryTerm blocks self-referencing termRelations -> 400
        when(mockGlossaryTermTable.getItem(Key.builder().partitionValue(term.getId()).build())).thenReturn(term);
        UpdateGlossaryTerm updateTerm = new UpdateGlossaryTerm(
                mockGlossaryTermTable, mockGlossaryTable, mockDomainTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(400, updateTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", term.getId()))
                .withBody(String.format("{\"termRelations\":{\"isA\":[\"%s\"]}}", term.getId()))).getStatusCode());

        // 6. Search (POST /search) supports GLOSSARY and GLOSSARY_TERM scopes
        SdkIterable<Page<Glossary>> oneGlossary = mock(SdkIterable.class);
        when(mockGlossaryDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(oneGlossary);
        when(oneGlossary.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(glossary))).iterator());

        when(mockGlossaryTermTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockGlossaryTermDomainIndex);
        SdkIterable<Page<GlossaryTerm>> oneTerm = mock(SdkIterable.class);
        when(mockGlossaryTermDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(oneTerm);
        when(oneTerm.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(term))).iterator());

        SearchAssets search = new SearchAssets(mockAssetTable, mockDomainTable, mockGlossaryTable, mockGlossaryTermTable, mapper);
        APIGatewayProxyResponseEvent searchGlossResp = search.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchScope\":\"GLOSSARY\",\"searchText\":\"Finance\"}"));
        assertEquals(200, searchGlossResp.getStatusCode());
        assertTrue(searchGlossResp.getBody().contains("glossaryItem"));
        assertTrue(searchGlossResp.getBody().contains("Finance"));

        APIGatewayProxyResponseEvent searchTermResp = search.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchScope\":\"GLOSSARY_TERM\",\"searchText\":\"Recurring\"}"));
        assertEquals(200, searchTermResp.getStatusCode());
        assertTrue(searchTermResp.getBody().contains("glossaryTermItem"));
        assertTrue(searchTermResp.getBody().contains("ARR"));

        // 7. DeleteGlossaryTerm & DeleteGlossary require DISABLED status first (409 when ENABLED)
        DeleteGlossaryTerm deleteTerm = new DeleteGlossaryTerm(
                mockGlossaryTermTable, mockGlossaryTable, mockAssetTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(409, deleteTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", term.getId()))).getStatusCode());

        // Disable term -> blocked (409) if Asset references it; succeeds (204) once unreferenced
        term.setStatus(GlossaryTermStatus.DISABLED);
        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetDomainIndex);
        SdkIterable<Page<Asset>> refAsset = mock(SdkIterable.class);
        SdkIterable<Page<Asset>> emptyAsset = mock(SdkIterable.class);
        when(mockAssetDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(refAsset, emptyAsset);
        when(refAsset.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                Asset.builder().id("a-1").domainId(DOMAIN_ID).glossaryTerms(List.of(term.getId())).build()))).iterator());
        when(emptyAsset.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator());

        assertEquals(409, deleteTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", term.getId()))).getStatusCode());
        assertEquals(204, deleteTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", term.getId()))).getStatusCode());

        // DeleteGlossary: ENABLED -> 409; DISABLED with child terms -> 409; DISABLED & empty -> 204
        DeleteGlossary deleteGlossary = new DeleteGlossary(
                mockGlossaryTable, mockGlossaryTermTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(409, deleteGlossary.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", glossary.getId()))).getStatusCode());

        glossary.setStatus(GlossaryStatus.DISABLED);
        SdkIterable<Page<GlossaryTerm>> hasChildTerm = mock(SdkIterable.class);
        SdkIterable<Page<GlossaryTerm>> noChildTerm = mock(SdkIterable.class);
        when(mockGlossaryTermGlossaryIndex.query(any(QueryEnhancedRequest.class))).thenReturn(hasChildTerm, noChildTerm);
        when(hasChildTerm.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(term))).iterator());
        when(noChildTerm.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<GlossaryTerm>emptyList())).iterator());

        assertEquals(409, deleteGlossary.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", glossary.getId()))).getStatusCode());
        assertEquals(204, deleteGlossary.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", glossary.getId()))).getStatusCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testAuditFixes_LatestRevResolutionDisabledParentGlossaryUsageRestrictionsProjectTermGuardsAndSearchFilter() throws Exception {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        // Fix #4: CreateAsset omitting typeRevision & form.typeRevision resolves actual rev "2" from LATEST
        String ftKey = IdUtils.buildTypeKey(DOMAIN_ID, "DataQualityForm");
        FormType ftRev2 = FormType.builder()
                .typeKey(ftKey).revisionKey("REV#2").name("DataQualityForm").revision("2")
                .domainId(DOMAIN_ID).status(FormTypeStatus.ENABLED)
                .model(FormTypeModel.builder().smithy(SAMPLE_SMITHY).build()).build();
        when(mockFormTypeTable.getItem(Key.builder().partitionValue(ftKey).sortValue("REV#2").build())).thenReturn(ftRev2);

        String atKey = IdUtils.buildTypeKey(DOMAIN_ID, "QualityTableType");
        AssetType atRev2 = AssetType.builder()
                .typeKey(atKey).revisionKey(Constants.ASSET_REVISION_LATEST).name("QualityTableType").revision("2")
                .domainId(DOMAIN_ID)
                .formsOutput(Map.of("qualityForm", FormEntryOutput.builder()
                        .typeName("DataQualityForm").typeRevision("2").required(true).build()))
                .build();
        when(mockAssetTypeTable.getItem(Key.builder().partitionValue(atKey).sortValue(Constants.ASSET_REVISION_LATEST).build()))
                .thenReturn(atRev2);

        // Fix #2: Attaching an ENABLED term whose parent Glossary is DISABLED -> 409
        Glossary disabledGloss = Glossary.builder()
                .id("gl-disabled").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID).status(GlossaryStatus.DISABLED).build();
        GlossaryTerm termUnderDisabledGloss = GlossaryTerm.builder()
                .id("gt-under-disabled").domainId(DOMAIN_ID).glossaryId("gl-disabled").status(GlossaryTermStatus.ENABLED).build();
        when(mockGlossaryTermTable.getItem(Key.builder().partitionValue("gt-under-disabled").build()))
                .thenReturn(termUnderDisabledGloss);
        when(mockGlossaryTable.getItem(Key.builder().partitionValue("gl-disabled").build()))
                .thenReturn(disabledGloss);

        CreateAsset createAsset = new CreateAsset(
                mockAssetTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable,
                mockAssetTypeTable, mockFormTypeTable, mockGlossaryTermTable, mockGlossaryTable, mapper);
        String bodyWithDisabledParentTerm = mapper.writeValueAsString(Map.of(
                "name", "OrdersV2",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "glossaryTerms", List.of("gt-under-disabled"),
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "content", "{\"ownerEmail\":\"a@b.com\",\"retentionDays\":7}"))));
        assertEquals(409, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(bodyWithDisabledParentTerm)).getStatusCode());

        // Without the disabled-parent term, CreateAsset resolves AssetType rev "2" and FormType rev "2"
        String bodyOmitRevs = mapper.writeValueAsString(Map.of(
                "name", "OrdersV2",
                "owningProjectIdentifier", PROJECT_ID,
                "typeIdentifier", "QualityTableType",
                "formsInput", List.of(Map.of(
                        "formName", "qualityForm",
                        "typeIdentifier", "DataQualityForm",
                        "content", "{\"ownerEmail\":\"a@b.com\",\"retentionDays\":7}"))));
        APIGatewayProxyResponseEvent rev2AssetResp = createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(bodyOmitRevs));
        assertEquals(201, rev2AssetResp.getStatusCode());
        assertTrue(rev2AssetResp.getBody().contains("\"typeRevision\":\"2\""));

        // Fix #2b: UpdateGlossaryTerm cannot enable a term whose parent Glossary is DISABLED -> 409
        UpdateGlossaryTerm updateTerm = new UpdateGlossaryTerm(
                mockGlossaryTermTable, mockGlossaryTable, mockDomainTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(409, updateTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "gt-under-disabled"))
                .withBody("{\"status\":\"ENABLED\"}")).getStatusCode());

        // Fix #3: Invalid usageRestrictions rejected with 400
        CreateGlossary createGlossary = new CreateGlossary(
                mockGlossaryTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable, mapper);
        assertEquals(400, createGlossary.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"name\":\"G\",\"owningProjectIdentifier\":\"%s\",\"usageRestrictions\":[\"BOGUS\"]}",
                        PROJECT_ID))).getStatusCode());

        // Fix #1: DeleteGlossaryTerm blocked when referenced by a Project (409) or child GlossaryTerm.termRelations (409)
        GlossaryTerm disabledTerm = GlossaryTerm.builder()
                .id("gt-ref").domainId(DOMAIN_ID).glossaryId("gl-disabled").status(GlossaryTermStatus.DISABLED).build();
        when(mockGlossaryTermTable.getItem(Key.builder().partitionValue("gt-ref").build())).thenReturn(disabledTerm);
        when(mockAssetTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetDomainIndex);
        SdkIterable<Page<Asset>> emptyAssets = mock(SdkIterable.class);
        when(mockAssetDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(emptyAssets);
        when(emptyAssets.iterator()).thenReturn(
                Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator(),
                Collections.singletonList(Page.create(Collections.<Asset>emptyList())).iterator());

        when(mockProjectTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockProjectDomainIndex);
        SdkIterable<Page<Project>> refProj = mock(SdkIterable.class);
        SdkIterable<Page<Project>> emptyProj = mock(SdkIterable.class);
        when(mockProjectDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(refProj, emptyProj);
        when(refProj.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(
                Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).glossaryTerms(List.of("gt-ref")).build()))).iterator());
        when(emptyProj.iterator()).thenReturn(Collections.singletonList(Page.create(Collections.<Project>emptyList())).iterator());

        DeleteGlossaryTerm deleteTerm = new DeleteGlossaryTerm(
                mockGlossaryTermTable, mockGlossaryTable, mockAssetTable, mockProjectTable,
                mockMembershipTable, mockUserProfileTable, mapper);
        // Blocked by Project reference
        assertEquals(409, deleteTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "gt-ref"))).getStatusCode());

        // Blocked by another GlossaryTerm's termRelations.isA
        when(mockGlossaryTermTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockGlossaryTermDomainIndex);
        SdkIterable<Page<GlossaryTerm>> childTerms = mock(SdkIterable.class);
        when(mockGlossaryTermDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(childTerms);
        GlossaryTerm childTerm = GlossaryTerm.builder()
                .id("gt-child").domainId(DOMAIN_ID).glossaryId("gl-disabled")
                .termRelations(GlossaryTerm.TermRelations.builder().isA(List.of("gt-ref")).build()).build();
        when(childTerms.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(childTerm))).iterator());
        assertEquals(409, deleteTerm.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "identifier", "gt-ref"))).getStatusCode());

        // Fix #5: Search(GLOSSARY_TERM, owningProjectIdentifier) filters by parent Glossary's owningProjectId
        when(mockGlossaryTable.index(Constants.GSI_BY_PROJECT)).thenReturn(mockGlossaryProjectIndex);
        SdkIterable<Page<Glossary>> projGloss = mock(SdkIterable.class);
        when(mockGlossaryProjectIndex.query(any(QueryEnhancedRequest.class))).thenReturn(projGloss);
        when(projGloss.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(disabledGloss))).iterator());

        SdkIterable<Page<GlossaryTerm>> mixedTerms = mock(SdkIterable.class);
        when(mockGlossaryTermDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(mixedTerms);
        GlossaryTerm foreignTerm = GlossaryTerm.builder()
                .id("gt-foreign").domainId(DOMAIN_ID).glossaryId("gl-other").name("Foreign").build();
        when(mixedTerms.iterator()).thenReturn(Collections.singletonList(Page.create(List.of(childTerm, foreignTerm))).iterator());

        SearchAssets search = new SearchAssets(mockAssetTable, mockDomainTable, mockGlossaryTable, mockGlossaryTermTable, mapper);
        APIGatewayProxyResponseEvent filteredResp = search.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(String.format("{\"searchScope\":\"GLOSSARY_TERM\",\"owningProjectIdentifier\":\"%s\"}", PROJECT_ID)));
        assertEquals(200, filteredResp.getStatusCode());
        assertTrue(filteredResp.getBody().contains("gt-child"));
        assertFalse(filteredResp.getBody().contains("gt-foreign"));
    }
}
