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

// ============================================================
// Glossary API (/v2/domains/{domainIdentifier}/glossaries)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/glossaries", code: 201)
operation CreateGlossary {
    input: CreateGlossaryInput
    output: GlossaryOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/glossaries/{identifier}", code: 200)
operation GetGlossary {
    input: DomainScopedIdInput
    output: GlossaryOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/glossaries/{identifier}", code: 200)
operation UpdateGlossary {
    input: UpdateGlossaryInput
    output: GlossaryOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/glossaries/{identifier}", code: 204)
operation DeleteGlossary {
    input: DomainScopedIdInput
    output: EmptyOutput
}

structure CreateGlossaryInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    owningProjectIdentifier: String
    status: String
    usageRestrictions: StringList
    clientToken: String
}

structure UpdateGlossaryInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    status: String
    usageRestrictions: StringList
    clientToken: String
}

structure GlossaryOutput {
    id: String
    domainId: String
    owningProjectId: String
    name: String
    description: String
    status: String
    usageRestrictions: StringList
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}

// ============================================================
// GlossaryTerm API (/v2/domains/{domainIdentifier}/glossary-terms)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/glossary-terms", code: 201)
operation CreateGlossaryTerm {
    input: CreateGlossaryTermInput
    output: GlossaryTermOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/glossary-terms/{identifier}", code: 200)
operation GetGlossaryTerm {
    input: DomainScopedIdInput
    output: GlossaryTermOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/glossary-terms/{identifier}", code: 200)
operation UpdateGlossaryTerm {
    input: UpdateGlossaryTermInput
    output: GlossaryTermOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/glossary-terms/{identifier}", code: 204)
operation DeleteGlossaryTerm {
    input: DomainScopedIdInput
    output: EmptyOutput
}

structure CreateGlossaryTermInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    glossaryIdentifier: String
    @required
    name: String
    shortDescription: String
    longDescription: String
    status: String
    termRelations: Document
    usageRestrictions: StringList
    clientToken: String
}

structure UpdateGlossaryTermInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    glossaryIdentifier: String
    name: String
    shortDescription: String
    longDescription: String
    status: String
    termRelations: Document
    usageRestrictions: StringList
}

structure GlossaryTermOutput {
    id: String
    domainId: String
    glossaryId: String
    name: String
    shortDescription: String
    longDescription: String
    status: String
    termRelations: Document
    usageRestrictions: StringList
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}
