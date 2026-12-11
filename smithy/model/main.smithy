$version: "2"

namespace com.example.datazone

use aws.api#service
use aws.apigateway#integration
use aws.auth#sigv4
use aws.protocols#restJson1

/// Simulated Amazon DataZone Control Plane & Catalog Service modeled in Smithy 2.0 (restJson1).
/// Single source of truth driving API Gateway OpenAPI generation (SpecRestApi) and backend route parity checks.
@service(sdkId: "DataZone", arnNamespace: "datazone")
@sigv4(name: "datazone")
@restJson1
@cors(
    origin: "*",
    maxAge: 600,
    additionalAllowedHeaders: [
        "Content-Type",
        "X-Amz-Date",
        "Authorization",
        "X-Api-Key",
        "X-Amz-Security-Token",
        "x-datazone-user-id"
    ],
    additionalExposedHeaders: [
        "x-amzn-ErrorType",
        "x-amzn-RequestId"
    ]
)
@integration(
    type: "aws_proxy",
    httpMethod: "POST",
    uri: "arn:aws:apigateway:${AWS::Region}:lambda:path/2015-03-31/functions/${AppHandlerArn}/invocations"
)
service DataZoneService {
    version: "2018-05-10"
    operations: [
        // Domain (5)
        CreateDomain
        ListDomains
        GetDomain
        UpdateDomain
        DeleteDomain

        // Project (5)
        CreateProject
        ListProjects
        GetProject
        UpdateProject
        DeleteProject

        // EnvironmentProfile (5)
        CreateEnvironmentProfile
        ListEnvironmentProfiles
        GetEnvironmentProfile
        UpdateEnvironmentProfile
        DeleteEnvironmentProfile

        // Environment (5)
        CreateEnvironment
        ListEnvironments
        GetEnvironment
        UpdateEnvironment
        DeleteEnvironment

        // SubscriptionTarget (5)
        CreateSubscriptionTarget
        ListSubscriptionTargets
        GetSubscriptionTarget
        UpdateSubscriptionTarget
        DeleteSubscriptionTarget

        // Asset, Listing & Search (8)
        CreateAsset
        GetAsset
        DeleteAsset
        CreateAssetRevision
        CreateListingChangeSet
        SearchListings
        GetListing
        Search

        // DataSource & DataSourceRun (8)
        CreateDataSource
        ListDataSources
        GetDataSource
        UpdateDataSource
        DeleteDataSource
        StartDataSourceRun
        ListDataSourceRuns
        GetDataSourceRun

        // SubscriptionRequest (7)
        CreateSubscriptionRequest
        ListSubscriptionRequests
        GetSubscriptionRequestDetails
        UpdateSubscriptionRequest
        DeleteSubscriptionRequest
        AcceptSubscriptionRequest
        RejectSubscriptionRequest

        // Subscription (3)
        ListSubscriptions
        CancelSubscription
        RevokeSubscription

        // SubscriptionGrant (5)
        CreateSubscriptionGrant
        ListSubscriptionGrants
        GetSubscriptionGrant
        DeleteSubscriptionGrant
        UpdateSubscriptionGrantStatus

        // UserProfile (4)
        CreateUserProfile
        GetUserProfile
        UpdateUserProfile
        SearchUserProfiles

        // ProjectMembership (3)
        CreateProjectMembership
        DeleteProjectMembership
        ListProjectMemberships

        // DomainUnit & EntityOwner (8)
        CreateDomainUnit
        ListDomainUnitsForParent
        GetDomainUnit
        UpdateDomainUnit
        DeleteDomainUnit
        AddEntityOwner
        RemoveEntityOwner
        ListEntityOwners

        // FormType, AssetType & SearchTypes (7)
        CreateFormType
        GetFormType
        DeleteFormType
        CreateAssetType
        GetAssetType
        DeleteAssetType
        SearchTypes

        // Glossary & GlossaryTerm (8)
        CreateGlossary
        GetGlossary
        UpdateGlossary
        DeleteGlossary
        CreateGlossaryTerm
        GetGlossaryTerm
        UpdateGlossaryTerm
        DeleteGlossaryTerm

        // DataProduct (5)
        CreateDataProduct
        GetDataProduct
        CreateDataProductRevision
        ListDataProductRevisions
        DeleteDataProduct

        // AssetFilter (5)
        CreateAssetFilter
        ListAssetFilters
        GetAssetFilter
        UpdateAssetFilter
        DeleteAssetFilter

        // Notification (1)
        ListNotifications
    ]
    errors: [
        ValidationException
        AccessDeniedException
        ResourceNotFoundException
        ConflictException
        InternalServerException
    ]
}

// --- Shared Common Types & Errors ---

list StringList {
    member: String
}

list DocumentList {
    member: Document
}

map StringMap {
    key: String
    value: String
}

@error("client")
@httpError(400)
structure ValidationException {
    code: String
    @required
    message: String
}

@error("client")
@httpError(403)
structure AccessDeniedException {
    code: String
    @required
    message: String
}

@error("client")
@httpError(404)
structure ResourceNotFoundException {
    code: String
    @required
    message: String
}

@error("client")
@httpError(409)
structure ConflictException {
    code: String
    @required
    message: String
}

@error("server")
@httpError(500)
structure InternalServerException {
    code: String
    @required
    message: String
}

structure EmptyOutput {}
