$version: "2"

namespace com.example.datazone

// ============================================================
// Domain API (/v2/domains)
// ============================================================

@http(method: "POST", uri: "/v2/domains", code: 201)
operation CreateDomain {
    input: CreateDomainInput
    output: DomainOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains", code: 200)
operation ListDomains {
    input: ListDomainsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}", code: 200)
operation GetDomain {
    input: DomainIdInput
    output: DomainOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}", code: 200)
operation UpdateDomain {
    input: UpdateDomainInput
    output: DomainOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}", code: 202)
operation DeleteDomain {
    input: DeleteDomainInput
    output: DeleteDomainOutput
}

structure CreateDomainInput {
    @required
    name: String
    description: String
    domainExecutionRole: String
    kmsKeyIdentifier: String
    domainVersion: String
    serviceRole: String
    singleSignOn: Document
    tags: StringMap
    clientToken: String
}

structure ListDomainsInput {
    @httpQuery("status")
    status: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure DomainIdInput {
    @httpLabel
    @required
    domainIdentifier: String
}

structure UpdateDomainInput {
    @httpLabel
    @required
    domainIdentifier: String
    name: String
    description: String
    domainExecutionRole: String
    serviceRole: String
    singleSignOn: Document
    tags: StringMap
    clientToken: String
}

structure DeleteDomainInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("clientToken")
    clientToken: String
    @httpQuery("skipDeletionCheck")
    skipDeletionCheck: Boolean
    @httpQuery("cascadeDelete")
    cascadeDelete: Boolean
}

structure DeleteDomainOutput {
    status: String
}

structure DomainOutput {
    id: String
    arn: String
    name: String
    description: String
    status: String
    domainVersion: String
    domainExecutionRole: String
    serviceRole: String
    kmsKeyIdentifier: String
    portalUrl: String
    rootDomainUnitId: String
    singleSignOn: Document
    tags: StringMap
    createdAt: String
    lastUpdatedAt: String
}

structure PaginatedListOutput {
    items: DocumentList
    nextToken: String
}

// ============================================================
// Project API (/v2/domains/{domainIdentifier}/projects)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/projects", code: 201)
operation CreateProject {
    input: CreateProjectInput
    output: ProjectOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/projects", code: 200)
operation ListProjects {
    input: ListProjectsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/projects/{identifier}", code: 200)
operation GetProject {
    input: DomainScopedIdInput
    output: ProjectOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/projects/{identifier}", code: 200)
operation UpdateProject {
    input: UpdateProjectInput
    output: ProjectOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/projects/{identifier}", code: 202)
operation DeleteProject {
    input: DeleteProjectInput
    output: EmptyOutput
}

structure DomainScopedIdInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
}

structure CreateProjectInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    glossaryTerms: StringList
    domainUnitId: String
    projectProfileId: String
    userParameters: DocumentList
}

structure ListProjectsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("userIdentifier")
    userIdentifier: String
    @httpQuery("groupIdentifier")
    groupIdentifier: String
    @httpQuery("name")
    name: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateProjectInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    glossaryTerms: StringList
}

structure DeleteProjectInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("skipDeletionCheck")
    skipDeletionCheck: Boolean
}

structure ProjectOutput {
    id: String
    domainId: String
    name: String
    description: String
    projectStatus: String
    glossaryTerms: StringList
    domainUnitId: String
    projectProfileId: String
    createdAt: String
    createdBy: String
    lastUpdatedAt: String
}
