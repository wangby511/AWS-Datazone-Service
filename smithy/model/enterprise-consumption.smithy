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
