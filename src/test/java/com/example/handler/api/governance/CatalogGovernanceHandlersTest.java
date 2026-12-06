package com.example.handler.api.governance;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.constant.Constants;
import com.example.handler.EnvironmentDispatcher;
import com.example.handler.api.asset.CreateAsset;
import com.example.handler.api.assettype.CreateAssetType;
import com.example.handler.api.assettype.DeleteAssetType;
import com.example.handler.api.assettype.GetAssetType;
import com.example.handler.api.assettype.SearchTypes;
import com.example.handler.api.formtype.CreateFormType;
import com.example.handler.api.formtype.DeleteFormType;
import com.example.handler.api.formtype.GetFormType;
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
    private DynamoDbTable<ProjectMembership> mockMembershipTable;
    @Mock
    private DynamoDbTable<UserProfile> mockUserProfileTable;
    @Mock
    private DynamoDbTable<FormType> mockFormTypeTable;
    @Mock
    private DynamoDbTable<AssetType> mockAssetTypeTable;
    @Mock
    private DynamoDbIndex<AssetType> mockAssetTypeDomainIndex;
    @Mock
    private DynamoDbTable<Asset> mockAssetTable;
    @Mock
    private DynamoDbIndex<Asset> mockAssetDomainIndex;

    private final ObjectMapper mapper = EnvironmentDispatcher.createDefaultObjectMapper();

    private static final String DOMAIN_ID = "dzd-123456789012345678901234567890123456";
    private static final String PROJECT_ID = "proj-1234567890123456789012345678901";
    private static final String OTHER_PROJECT_ID = "proj-9999999999999999999999999999999";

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

        String badBody = mapper.writeValueAsString(Map.of(
                "name", "DataQualityForm",
                "owningProjectIdentifier", PROJECT_ID,
                "model", Map.of("smithy", "not a valid smithy structure")));
        assertEquals(400, createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(badBody)).getStatusCode());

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

        when(mockFormTypeTable.getItem(Key.builder()
                .partitionValue(IdUtils.buildTypeKey(DOMAIN_ID, "DataQualityForm"))
                .sortValue(Constants.ASSET_REVISION_LATEST)
                .build())).thenReturn(rev1Latest);
        APIGatewayProxyResponseEvent rev2Resp = createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(validBody));
        assertEquals(201, rev2Resp.getStatusCode());
        assertTrue(rev2Resp.getBody().contains("\"revision\":\"2\""));

        when(mockProjectTable.getItem(Key.builder().partitionValue(OTHER_PROJECT_ID).build()))
                .thenReturn(Project.builder().id(OTHER_PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());
        String otherProjBody = mapper.writeValueAsString(Map.of(
                "name", "DataQualityForm",
                "owningProjectIdentifier", OTHER_PROJECT_ID,
                "model", Map.of("smithy", SAMPLE_SMITHY)));
        assertEquals(409, createFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(otherProjBody)).getStatusCode());

        GetFormType getFormType = new GetFormType(mockFormTypeTable, mapper);
        assertEquals(200, getFormType.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID, "formTypeIdentifier", "amazon.datazone.GlueTableFormType"))).getStatusCode());

        when(mockAssetTypeTable.index(Constants.GSI_BY_DOMAIN)).thenReturn(mockAssetTypeDomainIndex);
        SdkIterable<Page<AssetType>> atPages = mock(SdkIterable.class);
        when(mockAssetTypeDomainIndex.query(any(QueryEnhancedRequest.class))).thenReturn(atPages);
        AssetType referencingAt = AssetType.builder()
                .name("QualityTableAssetType").domainId(DOMAIN_ID)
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
    void testAssetTypeSearchTypesLatestRevisionResolutionAndRealtimeSchemaEnforcement() throws Exception {
        when(mockDomainTable.getItem(any(Key.class)))
                .thenReturn(Domain.builder().id(DOMAIN_ID).status(DomainStatus.AVAILABLE).build());
        when(mockProjectTable.getItem(Key.builder().partitionValue(PROJECT_ID).build()))
                .thenReturn(Project.builder().id(PROJECT_ID).domainId(DOMAIN_ID).projectStatus(ProjectStatus.ACTIVE).build());

        String formTypeKey = IdUtils.buildTypeKey(DOMAIN_ID, "DataQualityForm");
        FormType enabledFt = FormType.builder()
                .typeKey(formTypeKey).revisionKey(Constants.ASSET_REVISION_LATEST)
                .name("DataQualityForm").revision("2").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID)
                .status(FormTypeStatus.ENABLED)
                .model(FormTypeModel.builder().smithy(SAMPLE_SMITHY).build())
                .build();
        FormType disabledFt = enabledFt.toBuilder().status(FormTypeStatus.DISABLED).build();

        when(mockFormTypeTable.getItem(Key.builder().partitionValue(formTypeKey).sortValue("REV#2").build()))
                .thenReturn(disabledFt);
        CreateAssetType createAt = new CreateAssetType(
                mockAssetTypeTable, mockFormTypeTable, mockDomainTable, mockProjectTable,
                mockMembershipTable, mockUserProfileTable, mapper);
        String atReqBody = mapper.writeValueAsString(Map.of(
                "name", "QualityTableType",
                "owningProjectIdentifier", PROJECT_ID,
                "formsInput", Map.of("qualityForm", Map.of(
                        "typeIdentifier", "DataQualityForm",
                        "typeRevision", "2",
                        "required", true))));
        assertEquals(409, createAt.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(atReqBody)).getStatusCode());

        when(mockFormTypeTable.getItem(Key.builder().partitionValue(formTypeKey).sortValue("REV#2").build()))
                .thenReturn(enabledFt);
        assertEquals(201, createAt.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody(atReqBody)).getStatusCode());

        AssetType qualityAssetType = AssetType.builder()
                .typeKey(IdUtils.buildTypeKey(DOMAIN_ID, "QualityTableType"))
                .revisionKey(Constants.ASSET_REVISION_LATEST)
                .name("QualityTableType").revision("2").domainId(DOMAIN_ID).owningProjectId(PROJECT_ID)
                .formsOutput(Map.of("qualityForm", FormEntryOutput.builder()
                        .typeName("DataQualityForm").typeRevision("2").required(true).build()))
                .build();
        when(mockAssetTypeTable.getItem(Key.builder()
                .partitionValue(IdUtils.buildTypeKey(DOMAIN_ID, "QualityTableType"))
                .sortValue(Constants.ASSET_REVISION_LATEST).build())).thenReturn(qualityAssetType);

        CreateAsset createAsset = new CreateAsset(
                mockAssetTable, mockDomainTable, mockProjectTable, mockMembershipTable, mockUserProfileTable,
                mockAssetTypeTable, mockFormTypeTable, mapper);

        // Missing required form -> 400
        String missingFormBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable", "owningProjectIdentifier", PROJECT_ID, "typeIdentifier", "QualityTableType"));
        assertEquals(400, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID)).withBody(missingFormBody)).getStatusCode());

        // Missing @required field -> 400
        String missingFieldBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable", "owningProjectIdentifier", PROJECT_ID, "typeIdentifier", "QualityTableType",
                "formsInput", List.of(Map.of("formName", "qualityForm", "typeIdentifier", "DataQualityForm",
                        "content", "{\"ownerEmail\":\"data@example.com\"}"))));
        assertEquals(400, createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID)).withBody(missingFieldBody)).getStatusCode());

        // Valid payload omitting revisions -> resolves AssetType & FormType rev "2" and succeeds (201)
        String validAssetBody = mapper.writeValueAsString(Map.of(
                "name", "OrdersTable", "owningProjectIdentifier", PROJECT_ID, "typeIdentifier", "QualityTableType",
                "formsInput", List.of(Map.of("formName", "qualityForm", "typeIdentifier", "DataQualityForm",
                        "content", "{\"ownerEmail\":\"data@example.com\",\"retentionDays\":30,\"isPii\":true}"))));
        APIGatewayProxyResponseEvent okResp = createAsset.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID)).withBody(validAssetBody));
        assertEquals(201, okResp.getStatusCode());
        assertTrue(okResp.getBody().contains("\"typeRevision\":\"2\""));

        // SearchTypes managed=true & managed=false + GetAssetType + DeleteAssetType guard
        SearchTypes searchTypes = new SearchTypes(mockAssetTypeTable, mockFormTypeTable, mockDomainTable, mapper);
        assertTrue(searchTypes.handle(new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("domainIdentifier", DOMAIN_ID))
                .withBody("{\"searchScope\":\"ASSET_TYPE\",\"managed\":true,\"searchText\":\"Glue\"}")).getBody()
                .contains("amazon.datazone.GlueTableAssetType"));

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
}
