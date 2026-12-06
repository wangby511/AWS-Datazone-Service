$version: "2"

namespace com.example.datazone

// ============================================================
// FormType API (/v2/domains/{domainIdentifier}/form-types)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/form-types", code: 201)
operation CreateFormType {
    input: CreateFormTypeInput
    output: FormTypeOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/form-types/{formTypeIdentifier}", code: 200)
operation GetFormType {
    input: GetFormTypeInput
    output: FormTypeOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/form-types/{formTypeIdentifier}", code: 200)
operation DeleteFormType {
    input: DeleteFormTypeInput
    output: EmptyOutput
}

structure CreateFormTypeInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    owningProjectIdentifier: String
    @required
    model: Document
    status: String
}

structure GetFormTypeInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    formTypeIdentifier: String
    @httpQuery("revision")
    revision: String
}

structure DeleteFormTypeInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    formTypeIdentifier: String
}

structure FormTypeOutput {
    name: String
    revision: String
    domainId: String
    owningProjectId: String
    originDomainId: String
    originProjectId: String
    description: String
    model: Document
    status: String
    createdAt: String
    createdBy: String
}

// ============================================================
// AssetType API (/v2/domains/{domainIdentifier}/asset-types)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/asset-types", code: 201)
operation CreateAssetType {
    input: CreateAssetTypeInput
    output: AssetTypeOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/asset-types/{identifier}", code: 200)
operation GetAssetType {
    input: GetAssetTypeInput
    output: AssetTypeOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/asset-types/{identifier}", code: 200)
operation DeleteAssetType {
    input: DomainScopedIdInput
    output: EmptyOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/types-search", code: 200)
operation SearchTypes {
    input: SearchTypesInput
    output: SearchOutput
}

structure CreateAssetTypeInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    owningProjectIdentifier: String
    @required
    formsInput: Document
}

structure GetAssetTypeInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("revision")
    revision: String
}

structure SearchTypesInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    searchScope: String
    @required
    managed: Boolean
    searchText: String
    maxResults: Integer
    nextToken: String
}

structure AssetTypeOutput {
    name: String
    revision: String
    domainId: String
    owningProjectId: String
    originDomainId: String
    originProjectId: String
    description: String
    formsOutput: Document
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}
