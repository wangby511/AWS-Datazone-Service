$version: "2"

namespace com.example.datazone

// ============================================================
// UserProfile API (/v2/domains/{domainIdentifier}/user-profiles)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/user-profiles", code: 201)
operation CreateUserProfile {
    input: CreateUserProfileInput
    output: UserProfileOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/user-profiles/{userIdentifier}", code: 200)
operation GetUserProfile {
    input: GetUserProfileInput
    output: UserProfileOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/user-profiles/{userIdentifier}", code: 200)
operation UpdateUserProfile {
    input: UpdateUserProfileInput
    output: UserProfileOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/search-user-profiles", code: 200)
operation SearchUserProfiles {
    input: SearchUserProfilesInput
    output: PaginatedListOutput
}

structure CreateUserProfileInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    userIdentifier: String
    userType: String
    sessionName: String
    clientToken: String
}

structure GetUserProfileInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    userIdentifier: String
    @httpQuery("type")
    type: String
    @httpQuery("sessionName")
    sessionName: String
}

structure UpdateUserProfileInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    userIdentifier: String
    @required
    status: String
    type: String
    sessionName: String
}

structure SearchUserProfilesInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    userType: String
    searchText: String
    maxResults: Integer
    nextToken: String
}

structure UserProfileOutput {
    id: String
    domainId: String
    type: String
    status: String
    details: Document
    createdAt: String
    updatedAt: String
}

// ============================================================
// ProjectMembership API (/v2/domains/{domainIdentifier}/projects/{identifier}/...)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/projects/{identifier}/createMembership", code: 200)
operation CreateProjectMembership {
    input: CreateProjectMembershipInput
    output: EmptyOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/projects/{identifier}/deleteMembership", code: 204)
operation DeleteProjectMembership {
    input: DeleteProjectMembershipInput
    output: EmptyOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/projects/{identifier}/memberships", code: 200)
operation ListProjectMemberships {
    input: ListProjectMembershipsInput
    output: ListProjectMembershipsOutput
}

structure CreateProjectMembershipInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @required
    designation: String
    @required
    member: Document
}

structure DeleteProjectMembershipInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @required
    member: Document
}

structure ListProjectMembershipsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("sortBy")
    sortBy: String
    @httpQuery("sortOrder")
    sortOrder: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure ListProjectMembershipsOutput {
    members: DocumentList
    nextToken: String
}

// ============================================================
// DomainUnit API (/v2/domains/{domainIdentifier}/domain-units)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/domain-units", code: 201)
operation CreateDomainUnit {
    input: CreateDomainUnitInput
    output: DomainUnitOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/domain-units", code: 200)
operation ListDomainUnitsForParent {
    input: ListDomainUnitsForParentInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/domain-units/{identifier}", code: 200)
operation GetDomainUnit {
    input: DomainScopedIdInput
    output: DomainUnitOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/domain-units/{identifier}", code: 200)
operation UpdateDomainUnit {
    input: UpdateDomainUnitInput
    output: DomainUnitOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/domain-units/{identifier}", code: 200)
operation DeleteDomainUnit {
    input: DomainScopedIdInput
    output: EmptyOutput
}

structure CreateDomainUnitInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    parentDomainUnitIdentifier: String
    clientToken: String
}

structure ListDomainUnitsForParentInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("parentDomainUnitIdentifier")
    @required
    parentDomainUnitIdentifier: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateDomainUnitInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
}

structure DomainUnitOutput {
    id: String
    domainId: String
    name: String
    description: String
    parentDomainUnitId: String
    ancestorDomainUnitIds: StringList
    owners: DocumentList
    createdAt: String
    createdBy: String
    lastUpdatedAt: String
    lastUpdatedBy: String
}

// ============================================================
// EntityOwner API (/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/...)
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/addOwner", code: 201)
operation AddEntityOwner {
    input: EntityOwnerMutationInput
    output: EmptyOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/removeOwner", code: 204)
operation RemoveEntityOwner {
    input: EntityOwnerMutationInput
    output: EmptyOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/entities/{entityType}/{entityIdentifier}/owners", code: 200)
operation ListEntityOwners {
    input: ListEntityOwnersInput
    output: ListEntityOwnersOutput
}

structure EntityOwnerMutationInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    entityType: String
    @httpLabel
    @required
    entityIdentifier: String
    @required
    owner: Document
    clientToken: String
}

structure ListEntityOwnersInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    entityType: String
    @httpLabel
    @required
    entityIdentifier: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure ListEntityOwnersOutput {
    owners: DocumentList
    nextToken: String
}
