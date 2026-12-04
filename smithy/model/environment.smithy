$version: "2"

namespace com.example.datazone

// ============================================================
// EnvironmentProfile API (/v2/domains/{domainIdentifier}/environment-profiles)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/environment-profiles", code: 201)
operation CreateEnvironmentProfile {
    input: CreateEnvironmentProfileInput
    output: EnvironmentProfileOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/environment-profiles", code: 200)
operation ListEnvironmentProfiles {
    input: ListEnvironmentProfilesInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", code: 200)
operation GetEnvironmentProfile {
    input: DomainScopedIdInput
    output: EnvironmentProfileOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", code: 200)
operation UpdateEnvironmentProfile {
    input: UpdateEnvironmentProfileInput
    output: EnvironmentProfileOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/environment-profiles/{identifier}", code: 204)
operation DeleteEnvironmentProfile {
    input: DomainScopedIdInput
    output: EmptyOutput
}

structure CreateEnvironmentProfileInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    projectIdentifier: String
    @required
    environmentBlueprintIdentifier: String
    awsAccountId: String
    awsAccountRegion: String
    userParameters: DocumentList
}

structure ListEnvironmentProfilesInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("projectIdentifier")
    projectIdentifier: String
    @httpQuery("name")
    name: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateEnvironmentProfileInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    awsAccountId: String
    awsAccountRegion: String
    userParameters: DocumentList
}

structure EnvironmentProfileOutput {
    id: String
    domainId: String
    projectId: String
    name: String
    description: String
    environmentBlueprintId: String
    awsAccountId: String
    awsAccountRegion: String
    userParameters: DocumentList
    createdAt: String
    createdBy: String
    updatedAt: String
}

// ============================================================
// Environment API (/v2/domains/{domainIdentifier}/environments)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/environments", code: 201)
operation CreateEnvironment {
    input: CreateEnvironmentInput
    output: EnvironmentOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/environments", code: 200)
operation ListEnvironments {
    input: ListEnvironmentsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}", code: 200)
operation GetEnvironment {
    input: DomainScopedIdInput
    output: EnvironmentOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}", code: 200)
operation UpdateEnvironment {
    input: UpdateEnvironmentInput
    output: EnvironmentOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}", code: 204)
operation DeleteEnvironment {
    input: DomainScopedIdInput
    output: EmptyOutput
}

structure CreateEnvironmentInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    projectIdentifier: String
    environmentProfileIdentifier: String
    environmentConfigurationId: String
    environmentAccountIdentifier: String
    environmentAccountRegion: String
    glossaryTerms: StringList
    userParameters: DocumentList
}

structure ListEnvironmentsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("projectIdentifier")
    projectIdentifier: String
    @httpQuery("environmentProfileIdentifier")
    environmentProfileIdentifier: String
    @httpQuery("status")
    status: String
    @httpQuery("name")
    name: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateEnvironmentInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    glossaryTerms: StringList
    userParameters: DocumentList
}

structure EnvironmentOutput {
    id: String
    domainId: String
    projectId: String
    name: String
    description: String
    status: String
    provider: String
    environmentProfileId: String
    environmentConfigurationId: String
    environmentBlueprintId: String
    awsAccountId: String
    awsAccountRegion: String
    glossaryTerms: StringList
    userParameters: DocumentList
    createdAt: String
    createdBy: String
    updatedAt: String
}
