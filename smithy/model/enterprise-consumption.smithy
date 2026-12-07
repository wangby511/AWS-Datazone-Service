$version: "2"

namespace com.example.datazone

// ============================================================
// DataProduct API (/v2/domains/{domainIdentifier}/data-products)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/data-products", code: 201)
operation CreateDataProduct {
    input: CreateDataProductInput
    output: DataProductOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/data-products/{identifier}", code: 200)
operation GetDataProduct {
    input: GetDataProductInput
    output: DataProductOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/data-products/{identifier}/revisions", code: 201)
operation CreateDataProductRevision {
    input: CreateDataProductRevisionInput
    output: DataProductOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/data-products/{identifier}/revisions", code: 200)
operation ListDataProductRevisions {
    input: ListDataProductRevisionsInput
    output: PaginatedListOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/data-products/{identifier}", code: 204)
operation DeleteDataProduct {
    input: DomainScopedIdInput
    output: EmptyOutput
}

structure CreateDataProductInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    owningProjectIdentifier: String
    items: DocumentList
    formsInput: DocumentList
    glossaryTerms: StringList
    clientToken: String
}

structure GetDataProductInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("revision")
    revision: String
}

structure CreateDataProductRevisionInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @required
    name: String
    description: String
    items: DocumentList
    formsInput: DocumentList
    glossaryTerms: StringList
    clientToken: String
}

structure ListDataProductRevisionsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure DataProductOutput {
    id: String
    revision: String
    domainId: String
    owningProjectId: String
    name: String
    description: String
    status: String
    items: DocumentList
    formsOutput: DocumentList
    glossaryTerms: StringList
    listing: Document
    createdAt: String
    createdBy: String
    firstRevisionCreatedAt: String
    firstRevisionCreatedBy: String
}

// ============================================================
// AssetFilter API (/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters", code: 201)
operation CreateAssetFilter {
    input: CreateAssetFilterInput
    output: AssetFilterOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters", code: 200)
operation ListAssetFilters {
    input: ListAssetFiltersInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}", code: 200)
operation GetAssetFilter {
    input: AssetFilterIdInput
    output: AssetFilterOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}", code: 200)
operation UpdateAssetFilter {
    input: UpdateAssetFilterInput
    output: AssetFilterOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}", code: 204)
operation DeleteAssetFilter {
    input: AssetFilterIdInput
    output: EmptyOutput
}

structure AssetFilterIdInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    assetIdentifier: String
    @httpLabel
    @required
    identifier: String
}

structure CreateAssetFilterInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    assetIdentifier: String
    @required
    name: String
    description: String
    @required
    configuration: Document
    clientToken: String
}

structure ListAssetFiltersInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    assetIdentifier: String
    @httpQuery("status")
    status: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateAssetFilterInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    assetIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    configuration: Document
}

structure AssetFilterOutput {
    id: String
    domainId: String
    assetId: String
    name: String
    description: String
    configuration: Document
    effectiveColumnNames: StringList
    effectiveRowFilter: String
    status: String
    errorMessage: String
    createdAt: String
    createdBy: String
}
