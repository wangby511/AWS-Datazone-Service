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
