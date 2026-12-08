$version: "2"

namespace com.example.datazone

// ============================================================
// SubscriptionTarget API
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets", code: 201)
operation CreateSubscriptionTarget {
    input: CreateSubscriptionTargetInput
    output: SubscriptionTargetOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets", code: 200)
operation ListSubscriptionTargets {
    input: ListSubscriptionTargetsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", code: 200)
operation GetSubscriptionTarget {
    input: SubscriptionTargetIdInput
    output: SubscriptionTargetOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", code: 200)
operation UpdateSubscriptionTarget {
    input: UpdateSubscriptionTargetInput
    output: SubscriptionTargetOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}", code: 204)
operation DeleteSubscriptionTarget {
    input: SubscriptionTargetIdInput
    output: EmptyOutput
}

structure SubscriptionTargetIdInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpLabel
    @required
    targetIdentifier: String
}

structure CreateSubscriptionTargetInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @required
    name: String
    @required
    type: String
    provider: String
    manageAccessRole: String
    applicableAssetTypes: StringList
    authorizedPrincipals: StringList
    subscriptionTargetConfig: DocumentList
    subscriptionGrantCreationMode: String
    clientToken: String
}

structure ListSubscriptionTargetsInput {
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

structure UpdateSubscriptionTargetInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpLabel
    @required
    targetIdentifier: String
    name: String
    provider: String
    manageAccessRole: String
    applicableAssetTypes: StringList
    authorizedPrincipals: StringList
    subscriptionTargetConfig: DocumentList
    subscriptionGrantCreationMode: String
    clientToken: String
}

structure SubscriptionTargetOutput {
    id: String
    domainId: String
    environmentId: String
    projectId: String
    name: String
    type: String
    provider: String
    manageAccessRole: String
    applicableAssetTypes: StringList
    authorizedPrincipals: StringList
    subscriptionTargetConfig: DocumentList
    subscriptionGrantCreationMode: String
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}

// ============================================================
// SubscriptionRequest API
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/subscription-requests", code: 201)
operation CreateSubscriptionRequest {
    input: CreateSubscriptionRequestInput
    output: SubscriptionRequestOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/subscription-requests", code: 200)
operation ListSubscriptionRequests {
    input: ListSubscriptionRequestsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", code: 200)
operation GetSubscriptionRequestDetails {
    input: DomainScopedIdInput
    output: SubscriptionRequestOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", code: 200)
operation UpdateSubscriptionRequest {
    input: UpdateSubscriptionRequestInput
    output: SubscriptionRequestOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/subscription-requests/{identifier}", code: 204)
operation DeleteSubscriptionRequest {
    input: DomainScopedIdInput
    output: EmptyOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/subscription-requests/{identifier}/accept", code: 200)
operation AcceptSubscriptionRequest {
    input: DecisionCommentInput
    output: SubscriptionRequestOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/subscription-requests/{identifier}/reject", code: 200)
operation RejectSubscriptionRequest {
    input: DecisionCommentInput
    output: SubscriptionRequestOutput
}

structure CreateSubscriptionRequestInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    requestReason: String
    @required
    subscribedListings: DocumentList
    @required
    subscribedPrincipals: DocumentList
    clientToken: String
}

structure ListSubscriptionRequestsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("approverProjectId")
    approverProjectId: String
    @httpQuery("owningProjectId")
    owningProjectId: String
    @httpQuery("subscribedListingId")
    subscribedListingId: String
    @httpQuery("status")
    status: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateSubscriptionRequestInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @required
    requestReason: String
}

structure DecisionCommentInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    decisionComment: String
    assetScopes: DocumentList
}

structure SubscriptionRequestOutput {
    id: String
    domainId: String
    status: String
    requestReason: String
    decisionComment: String
    reviewerId: String
    existingSubscriptionId: String
    subscribedListings: DocumentList
    subscribedPrincipals: DocumentList
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}

// ============================================================
// Subscription API
// ============================================================

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/subscriptions", code: 200)
operation ListSubscriptions {
    input: ListSubscriptionsInput
    output: PaginatedListOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/subscriptions/{identifier}/cancel", code: 200)
operation CancelSubscription {
    input: DomainScopedIdInput
    output: SubscriptionOutput
}

@idempotent
@http(method: "PUT", uri: "/v2/domains/{domainIdentifier}/subscriptions/{identifier}/revoke", code: 200)
operation RevokeSubscription {
    input: RevokeSubscriptionInput
    output: SubscriptionOutput
}

structure ListSubscriptionsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("owningProjectId")
    owningProjectId: String
    @httpQuery("approverProjectId")
    approverProjectId: String
    @httpQuery("subscribedListingId")
    subscribedListingId: String
    @httpQuery("subscriptionRequestIdentifier")
    subscriptionRequestIdentifier: String
    @httpQuery("status")
    status: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure RevokeSubscriptionInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    retainPermissions: Boolean
}

structure SubscriptionOutput {
    id: String
    domainId: String
    status: String
    retainPermissions: Boolean
    subscriptionRequestId: String
    subscribedListing: Document
    subscribedPrincipal: Document
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}

// ============================================================
// SubscriptionGrant API
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/subscription-grants", code: 200)
operation CreateSubscriptionGrant {
    input: CreateSubscriptionGrantInput
    output: SubscriptionGrantOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/subscription-grants", code: 200)
operation ListSubscriptionGrants {
    input: ListSubscriptionGrantsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/subscription-grants/{identifier}", code: 200)
operation GetSubscriptionGrant {
    input: DomainScopedIdInput
    output: SubscriptionGrantOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/subscription-grants/{identifier}", code: 200)
operation DeleteSubscriptionGrant {
    input: DomainScopedIdInput
    output: SubscriptionGrantOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/subscription-grants/{identifier}/status/{assetIdentifier}", code: 200)
operation UpdateSubscriptionGrantStatus {
    input: UpdateSubscriptionGrantStatusInput
    output: SubscriptionGrantOutput
}

structure CreateSubscriptionGrantInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    environmentIdentifier: String
    subscriptionTargetIdentifier: String
    @required
    grantedEntity: Document
    assetTargetNames: DocumentList
    clientToken: String
}

structure ListSubscriptionGrantsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("environmentId")
    environmentId: String
    @httpQuery("subscriptionId")
    subscriptionId: String
    @httpQuery("subscriptionTargetId")
    subscriptionTargetId: String
    @httpQuery("subscribedListingId")
    subscribedListingId: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateSubscriptionGrantStatusInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpLabel
    @required
    assetIdentifier: String
    @required
    status: String
    targetName: String
    failureCause: Document
}

structure SubscriptionGrantOutput {
    id: String
    domainId: String
    subscriptionId: String
    subscriptionTargetId: String
    environmentId: String
    status: String
    grantedEntity: Document
    assets: DocumentList
    createdAt: String
    createdBy: String
    updatedAt: String
    updatedBy: String
}
