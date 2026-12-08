$version: "2"

namespace com.example.datazone

// ============================================================
// Asset, Listing & Search API
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/assets", code: 201)
operation CreateAsset {
    input: CreateAssetInput
    output: AssetOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/assets/{identifier}", code: 200)
operation GetAsset {
    input: GetAssetInput
    output: AssetOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/assets/{identifier}", code: 204)
operation DeleteAsset {
    input: DomainScopedIdInput
    output: EmptyOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/assets/{identifier}/revisions", code: 201)
operation CreateAssetRevision {
    input: CreateAssetRevisionInput
    output: AssetOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/listings/change-set", code: 200)
operation CreateListingChangeSet {
    input: CreateListingChangeSetInput
    output: CreateListingChangeSetOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/listings/search", code: 200)
operation SearchListings {
    input: SearchListingsInput
    output: SearchOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/listings/{identifier}", code: 200)
operation GetListing {
    input: GetListingInput
    output: ListingOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/search", code: 200)
operation Search {
    input: SearchInput
    output: SearchOutput
}

structure CreateAssetInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    owningProjectIdentifier: String
    @required
    typeIdentifier: String
    typeRevision: String
    externalIdentifier: String
    glossaryTerms: StringList
    formsInput: DocumentList
    clientToken: String
}

structure GetAssetInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("revision")
    revision: String
}

structure CreateAssetRevisionInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    typeRevision: String
    glossaryTerms: StringList
    formsInput: DocumentList
    clientToken: String
}

structure AssetOutput {
    id: String
    revision: String
    domainId: String
    owningProjectId: String
    name: String
    description: String
    typeIdentifier: String
    typeRevision: String
    externalIdentifier: String
    glossaryTerms: StringList
    formsOutput: DocumentList
    listing: Document
    createdAt: String
    createdBy: String
    firstRevisionCreatedAt: String
    firstRevisionCreatedBy: String
}

structure CreateListingChangeSetInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    action: String
    @required
    entityIdentifier: String
    entityRevision: String
    @required
    entityType: String
    clientToken: String
}

structure CreateListingChangeSetOutput {
    listingId: String
    listingRevision: String
    status: String
}

structure SearchListingsInput {
    @httpLabel
    @required
    domainIdentifier: String
    searchText: String
    filters: Document
    maxResults: Integer
    nextToken: String
}

structure GetListingInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("listingRevision")
    listingRevision: String
}

structure ListingOutput {
    id: String
    listingRevision: String
    domainId: String
    name: String
    description: String
    status: String
    item: Document
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}

structure SearchInput {
    @httpLabel
    @required
    domainIdentifier: String
    searchScope: String
    owningProjectIdentifier: String
    searchText: String
    maxResults: Integer
    nextToken: String
}

structure SearchOutput {
    items: DocumentList
    totalMatchCount: Integer
    nextToken: String
}
