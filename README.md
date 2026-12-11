# ☁️ AWS DataZone Mock Service (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB%20%7C%20SQS-yellow)](https://aws.amazon.com/)

A backend service built on AWS Lambda, Amazon DynamoDB, and Amazon SQS that faithfully simulates core resource management workflows from the [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html). It provides end-to-end coverage across **multi-tenant RBAC governance, catalog schema & business glossary governance, enterprise packaged consumption (`DataProduct` & `AssetFilter`), asynchronous control-plane state machines + notifications, and data production-to-consumption workflows**:
**Domain / DomainUnit / UserProfile → Project / ProjectMembership → FormType / AssetType / Glossary / GlossaryTerm → EnvironmentProfile → Environment → DataSource / DataSourceRun → Asset / AssetFilter / DataProduct / Listing / Search → SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant → Notification** (**97** `/v2` RESTful routes, **22** DynamoDB tables).

## 📚 Table of Contents
- [Architecture](#-architecture)
- [Quick Start](#-quick-start)
- [API Reference](#-api-reference)
  - [1. Domain / DomainUnit / UserProfile / Project / Membership](#1-domain--domainunit--userprofile--project--membership-apis)
  - [2. EnvironmentProfile & Environment](#2-environmentprofile--environment-apis)
  - [3. Asset / AssetFilter / DataProduct / Listing / Search / FormType / AssetType / Glossary](#3-asset--assetfilter--dataproduct--listing--search--formtype--assettype--glossary-apis)
  - [4. DataSource & DataSourceRun](#4-datasource--datasourcerun-apis)
  - [5. SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant](#5-subscriptiontarget--subscriptionrequest--subscription--subscriptiongrant-apis)
  - [6. Asynchronous Control Plane & Notifications](#6-asynchronous-control-plane--notifications)
- [Developer Guide](#-developer-guide)

## 🏗 Architecture

* **Contract Layer (Spec-First / Smithy 2.0 + IAM SigV4)**: `smithy/model/*.smithy` defines all 97 DataZone APIs using AWS standard `restJson1`, `@sigv4(name: "datazone")`, `@cors`, and `@aws.apigateway#integration` traits as the single source of truth. Running `mvn clean package` validates the model during `generate-resources` and generates an API Gateway-ready OpenAPI 3.0 spec (`target/smithy/openapi/openapi/DataZoneService.openapi.json`) with `aws.auth.sigv4` (`x-amazon-apigateway-authtype: awsSigv4`) on all 97 API operations (leaving CORS `OPTIONS` preflight unauthenticated), consumed directly by CDK `SpecRestApi`.
* **Compute Layer**: Two AWS Lambda (Java 17) entrypoints packaged in the same shaded Fat Jar:
  * **API Dispatcher (`EnvironmentDispatcher`)**: handles API Gateway proxy integration events for all 97 `/v2` routes.
  * **Async Control-Plane Worker (`AsyncControlPlaneWorker`)**: consumes `SQSEvent` batches from Amazon SQS (`reportBatchItemFailures: true`) to advance long-running control-plane state machines idempotently and emit domain `Notification` records.
* **Routing, Request Correlation & Idempotency Layer**:
  * `EnvironmentDispatcher` + Trie-based `RouteRouter` dispatch all 97 `/v2` routes (supporting both O(1) explicit `SpecRestApi` route templates and `{proxy+}` dynamic path resolution), with unit tests enforcing 1-to-1 route parity and SigV4 OpenAPI security compliance.
  * **AWS Request Correlation (`x-amzn-RequestId`) & Observability**: Every response (2xx, 204, 4xx, 5xx, and idempotent replays) carries `x-amzn-RequestId` (resolved from Lambda `Context.awsRequestId` → API Gateway `requestContext.requestId` → UUID) alongside `x-amzn-ErrorType` on errors and structured single-line JSON access logs (`requestId`, `httpMethod`, `path`, `caller`, `authSource`, `callerAccountId`, `canonicalRoleArn`, `statusCode`, `idempotentReplay`, `durationMs`).
  * **Protocol-Level `clientToken` Idempotency**: `IdempotencyManager` backed by the `IdempotencyRecord` DynamoDB table (24-hour TTL on `expiresAt`) validates `clientToken` (AWS pattern `[\x21-\x7E]{1,128}`) in JSON bodies and query parameters (e.g., `DeleteDomain?clientToken=...`) on mutating requests (`POST`/`PUT`/`PATCH`/`DELETE`), computes a canonical SHA-256 request fingerprint over query params and body, replays exact cached 2xx responses on retry, returns `409 ConflictException` when a token is reused with different parameters, and never caches 4xx/5xx failures.
* **IAM SigV4 Caller Identity & Multi-Tenant Authorization Layer (RBAC)**:
  * `CallerContextUtils` resolves the verified AWS IAM SigV4 caller from `requestContext.identity.userArn` FIRST (cannot be spoofed by untrusted headers) and normalizes STS assumed-role ARNs (`arn:aws:sts::<acct>:assumed-role/<role>/<session>` → `arn:aws:iam::<acct>:role/<role>` + `sessionName` verification) to resolve `UserProfile` → `ProjectMembership` and `DomainUnit` ownership.
  * Configurable `AUTH_MODE` environment variable:
    * **`SIGV4_STRICT`** (default for `prod`): requires a verified API Gateway IAM SigV4 `requestContext.identity.userArn`, completely ignores `x-datazone-user-id`, and rejects unauthenticated calls with `403 AccessDeniedException`.
    * **`HYBRID`** (default for `personal`/`dev`/local tests): prefers verified SigV4 `userArn` whenever present, falling back to `x-datazone-user-id` or `"SYSTEM"` only when invoked without SigV4 context.
  * `AuthorizationUtils` enforces a **global domain-level inactive-caller gate** (blocking `DEACTIVATED` / `NOT_ASSIGNED` users on both read and write APIs) plus `ProjectMembership` roles and inherited `DomainUnit` ownership (returning `403 AccessDeniedException` on unauthorized calls):
  * `PROJECT_OWNER`: `Update/DeleteProject`, `Create/DeleteProjectMembership`, `Create/Update/DeleteEnvironmentProfile`, `Create/Update/DeleteSubscriptionTarget`, `Accept/RejectSubscriptionRequest`, `CancelSubscription` (consumer), `RevokeSubscription` (approver).
  * `PROJECT_OWNER` / `PROJECT_CONTRIBUTOR`: `Create/Update/DeleteEnvironment`, `Create/DeleteAsset`, `CreateAssetRevision`, `Create/Update/DeleteAssetFilter`, `Create/DeleteDataProduct`, `CreateDataProductRevision`, `CreateListingChangeSet`, `Create/DeleteFormType`, `Create/DeleteAssetType`, `Create/Update/DeleteGlossary`, `Create/Update/DeleteGlossaryTerm`, `Create/Update/DeleteDataSource`, `StartDataSourceRun`, `Create/Update/DeleteSubscriptionRequest`, `Create/DeleteSubscriptionGrant`, `UpdateSubscriptionGrantStatus`.
  * `DomainUnit` Owner (direct owner or inherited from any ancestor unit): `Create/Update/DeleteDomainUnit`, `Add/RemoveEntityOwner`, plus Root `DomainUnit` Owner governance over `Update/DeleteDomain` and `Create/UpdateUserProfile`.
* **Catalog Schema & Glossary Governance**: `FormSchemaValidator` and `CatalogGovernanceUtils` parse `FormType.model.smithy` DSL and validate required forms, `@required` fields, JSON value types, and undeclared fields in real time during `CreateAsset`, `CreateAssetRevision`, `CreateDataProduct`, `CreateDataProductRevision`, `CreateProject`, and `UpdateProject`, while verifying `GlossaryTerm` existence and `ENABLED` status.
* **Enterprise Packaged Consumption & Fine-Grained Filtering (`DataProduct` & `AssetFilter`)**:
  * Bundle multiple same-project `Asset` revisions into versioned, publishable `DataProduct` packages (`CreateListingChangeSet(DATA_PRODUCT)`, `Search(DATA_PRODUCT)`, `SearchListings`, `GetListing`, and multi-asset `SubscriptionGrant` provisioning).
  * Define column-level (`columnConfiguration`) or row-level (`rowConfiguration`, 12 recursive predicate operators) `AssetFilter`s validated by `AssetFilterValidator` (mutually exclusive union + asset schema column validation, computing `effectiveColumnNames` / `effectiveRowFilter`). `CreateAssetRevision` automatically re-validates attached filters on schema drift (`VALID` ↔ `INVALID` with `errorMessage`), and `AcceptSubscriptionRequest` binds `assetScopes.filterIds` onto both automatic and subsequent manual `SubscriptionGrant`s.
* **Asynchronous Control Plane (SQS + Worker State Machine + Notifications)**:
  * Controlled via `ASYNC_TASK_QUEUE_URL`: when configured (default in CDK deployments), long-running mutations return non-terminal states immediately and enqueue typed `AsyncTaskMessage` tasks onto SQS (`AsyncTaskPublisher`), while remaining 100% backward-compatible in synchronous mode when unset.
  * `CreateEnvironment` → `CREATING` → `AsyncControlPlaneWorker` (`PROVISION_ENVIRONMENT`) → `ACTIVE` | `CREATE_FAILED` + `Notification` (`ENVIRONMENT_PROVISIONING`).
  * `StartDataSourceRun` → `REQUESTED` (`DataSource.status = RUNNING`) → `AsyncControlPlaneWorker` (`EXECUTE_DATA_SOURCE_RUN`) → `RUNNING` → `SUCCESS` | `PARTIALLY_SUCCEEDED` | `FAILED` (imports assets, restores `DataSource.status = READY`) + `Notification` (`DATA_SOURCE_RUN`).
  * `AcceptSubscriptionRequest` (auto-grants) → `SubscriptionGrant` `PENDING` / `GRANT_PENDING` → `AsyncControlPlaneWorker` (`PROVISION_SUBSCRIPTION_GRANT`) → retries via SQS partial batch failure if target `Environment` is still `CREATING`, then transitions `IN_PROGRESS` → `COMPLETED` (`GRANTED`) | `GRANT_FAILED` + `Notification` (`SUBSCRIPTION_GRANT`).
* **Persistence Layer** (22 DynamoDB tables via AWS SDK v2 Enhanced Client):
  * **Domain** (`DOMAIN_TABLE_NAME`): PK `id`
  * **DomainUnit** (`DOMAIN_UNIT_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-parent`
  * **UserProfile** (`USER_PROFILE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-user-key`
  * **Project** (`PROJ_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-domain-unit`
  * **ProjectMembership** (`PROJECT_MEMBERSHIP_TABLE_NAME`): Composite PK `projectId` + `memberKey`, GSIs `by-domain`, `by-member`
  * **EnvironmentProfile** (`ENV_PROFILE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`
  * **Environment** (`ENV_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`, `by-profile`
  * **Asset** (`ASSET_TABLE_NAME`): Composite PK `id` + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`, `by-external-id`, `by-listing-id`
  * **AssetFilter** (`ASSET_FILTER_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-asset`
  * **DataProduct** (`DATA_PRODUCT_TABLE_NAME`): Composite PK `id` + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`, `by-listing-id`
  * **FormType** (`FORM_TYPE_TABLE_NAME`): Composite PK `typeKey` (`<domainId>#<name>`) + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`
  * **AssetType** (`ASSET_TYPE_TABLE_NAME`): Composite PK `typeKey` (`<domainId>#<name>`) + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`
  * **Glossary** (`GLOSSARY_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`
  * **GlossaryTerm** (`GLOSSARY_TERM_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-glossary`
  * **DataSource** (`DATA_SOURCE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`, `by-environment`
  * **DataSourceRun** (`DATA_SOURCE_RUN_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-data-source`
  * **SubscriptionTarget** (`SUBSCRIPTION_TARGET_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-environment`, `by-project`
  * **SubscriptionRequest** (`SUBSCRIPTION_REQUEST_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-approver-project`, `by-requester-project`
  * **Subscription** (`SUBSCRIPTION_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-listing`, `by-owning-project`, `by-approver-project`
  * **SubscriptionGrant** (`SUBSCRIPTION_GRANT_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-subscription`, `by-target`, `by-environment`
  * **IdempotencyRecord** (`IDEMPOTENCY_TABLE_NAME`): PK `tokenKey`, TTL attribute `expiresAt` (24-hour `clientToken` deduplication & parameter-mismatch detection)
  * **Notification** (`NOTIFICATION_TABLE_NAME`): PK `id`, GSI `by-domain` (`domainIdentifier`) — domain events & async control-plane task notifications

## 🚀 Quick Start

```bash
mvn clean package   # Validate Smithy model + compile + run all unit tests + build shaded Fat Jar
mvn clean test      # Run unit tests only
```

---

## 📖 API Reference

### 1. Domain / DomainUnit / UserProfile / Project / Membership APIs
* **Domain**: `POST /v2/domains` (`CreateDomain`, auto-creates root `DomainUnit`, 201) · `GET /v2/domains` (`ListDomains`, `?status=`) · `GET/PUT/DELETE /v2/domains/{domainIdentifier}` (`?skipDeletionCheck=` / `?cascadeDelete=`, 202)
* **DomainUnit & EntityOwner** (up to 5 hierarchy levels, matching AWS DataZone quotas):
  * `POST /v2/domains/{domainIdentifier}/domain-units` (`CreateDomainUnit`, 201) · `GET .../domain-units?parentDomainUnitIdentifier=` (`ListDomainUnitsForParent`, 200)
  * `GET / PUT / DELETE /v2/domains/{domainIdentifier}/domain-units/{identifier}` (blocks deleting root unit, units with child units, or units containing projects)
  * `POST .../entities/{entityType}/{entityIdentifier}/addOwner` (201) · `POST .../removeOwner` (blocks removing the last owner of the root unit, 204) · `GET .../owners` (200)
* **UserProfile**:
  * `POST /v2/domains/{domainIdentifier}/user-profiles` (`CreateUserProfile`, 201) · `GET / PUT .../user-profiles/{userIdentifier}` (lookup by `id`, IAM ARN, or username; blocks setting a project's sole `PROJECT_OWNER` to `DEACTIVATED` / `NOT_ASSIGNED`) · `POST .../search-user-profiles` (`SearchUserProfiles`, 200)
* **Project & ProjectMembership**:
  * `POST /v2/domains/{domainIdentifier}/projects` (`CreateProject`, validates `domainUnitId` and auto-assigns authenticated creator as initial `PROJECT_OWNER`, 201) · `GET .../projects` (`?name=&userIdentifier=&groupIdentifier=`) · `GET/PATCH/DELETE .../projects/{identifier}`
  * `POST .../projects/{identifier}/createMembership` (200) · `POST .../projects/{identifier}/deleteMembership` (blocks removing the last `PROJECT_OWNER`, 204) · `GET .../projects/{identifier}/memberships` (200)

### 2. EnvironmentProfile & Environment APIs
* `POST/GET /v2/domains/{domainIdentifier}/environment-profiles` · `GET/PUT/DELETE .../environment-profiles/{identifier}`
* `POST/GET /v2/domains/{domainIdentifier}/environments` (supports both V1 `environmentProfileIdentifier` and V2 `environmentConfigurationId`)
* `GET/PATCH/DELETE /v2/domains/{domainIdentifier}/environments/{identifier}` (blocks deletion if `DataSource`, `SubscriptionTarget`, or active `SubscriptionGrant` exists)

### 3. Asset / AssetFilter / DataProduct / Listing / Search / FormType / AssetType / Glossary APIs
* **Asset / Listing / Search**:
  * `POST /v2/domains/{domainIdentifier}/assets` (`CreateAsset`, real-time validation of `AssetType` required forms, `FormType` Smithy schemas, and `GlossaryTerm` status, 201)
  * `GET /v2/domains/{domainIdentifier}/assets/{identifier}` (`GetAsset`, `?revision=`)
  * `POST /v2/domains/{domainIdentifier}/assets/{identifier}/revisions` (`CreateAssetRevision`, real-time schema & glossary validation + automatic re-evaluation of attached `AssetFilter`s on schema drift, 201)
  * `DELETE /v2/domains/{domainIdentifier}/assets/{identifier}` (`DeleteAsset`, blocks `ACTIVE` listings, `APPROVED` subscriptions, assets packaged in a `DataProduct`, and attached `AssetFilter`s referenced by active `SubscriptionGrant`s; cleans up all revisions and unreferenced filters, 204)
  * `POST /v2/domains/{domainIdentifier}/search` (`Search`, supports all 4 `searchScope` values: `ASSET`, `DATA_PRODUCT`, `GLOSSARY`, `GLOSSARY_TERM`)
  * `POST /v2/domains/{domainIdentifier}/listings/change-set` (`CreateListingChangeSet`, supports `PUBLISH` / `UNPUBLISH` for both `ASSET` and `DATA_PRODUCT`, 200)
  * `POST /v2/domains/{domainIdentifier}/listings/search` (`SearchListings`, returns catalog-visible `ACTIVE` `assetListing` and `dataProductListing` items, 200)
  * `GET /v2/domains/{domainIdentifier}/listings/{identifier}` (`GetListing`, `?listingRevision=`, supports `assetListing` and `dataProductListing`, 200)
* **DataProduct** (enterprise multi-asset packages):
  * `POST /v2/domains/{domainIdentifier}/data-products` (`CreateDataProduct`, validates same-project `Asset` items, form schemas, and `GlossaryTerm`s, 201)
  * `GET /v2/domains/{domainIdentifier}/data-products/{identifier}` (`GetDataProduct`, `?revision=`, 200)
  * `POST /v2/domains/{domainIdentifier}/data-products/{identifier}/revisions` (`CreateDataProductRevision`, auto-increments revision with full validation, 201)
  * `GET /v2/domains/{domainIdentifier}/data-products/{identifier}/revisions` (`ListDataProductRevisions`, 200)
  * `DELETE /v2/domains/{domainIdentifier}/data-products/{identifier}` (`DeleteDataProduct`, blocks `ACTIVE` listings and `APPROVED` subscriptions, deletes all revisions, 204)
* **AssetFilter** (column-level & row-level fine-grained access filters):
  * `POST /v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters` (`CreateAssetFilter`, enforces `columnConfiguration` vs `rowConfiguration` union exclusivity and column schema validation, computes `effectiveColumnNames` / `effectiveRowFilter`, 201)
  * `GET /v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters` (`ListAssetFilters`, `?status=VALID|INVALID`, returns AWS `AssetFilterSummary` items, 200)
  * `GET / PATCH / DELETE /v2/domains/{domainIdentifier}/assets/{assetIdentifier}/filters/{identifier}` (blocks deletion if referenced by an active `SubscriptionGrant.assets[].assetScope.filterIds`, 204)
* **FormType / AssetType / SearchTypes**:
  * `POST /v2/domains/{domainIdentifier}/form-types` (`CreateFormType`, parses and validates Smithy DSL, supports same-project revision increments, 201) · `GET/DELETE .../form-types/{formTypeIdentifier}` (supports built-in `amazon.datazone.*` managed types; blocks deletion if referenced by `AssetType`, `Asset`, or `DataProduct`)
  * `POST /v2/domains/{domainIdentifier}/asset-types` (`CreateAssetType`, validates referenced `FormType`s exist and are `ENABLED`, supports revision increments, 201) · `GET/DELETE .../asset-types/{identifier}` (blocks deletion if referenced by any `Asset`)
  * `POST /v2/domains/{domainIdentifier}/types-search` (`SearchTypes`, supports `ASSET_TYPE` / `FORM_TYPE` and `managed=true|false`)
* **Glossary / GlossaryTerm**:
  * `POST /v2/domains/{domainIdentifier}/glossaries` (`CreateGlossary`, 201) · `GET/PATCH/DELETE .../glossaries/{identifier}` (requires `DISABLED` status and no child `GlossaryTerm`s before deletion, 204)
  * `POST /v2/domains/{domainIdentifier}/glossary-terms` (`CreateGlossaryTerm`, validates `termRelations` targets exist, 201) · `GET/PATCH/DELETE .../glossary-terms/{identifier}` (blocks self-references; requires `DISABLED` status and no `Asset`/`DataProduct` references before deletion, 204)

### 4. DataSource & DataSourceRun APIs
* `POST/GET /v2/domains/{domainIdentifier}/data-sources` (`CreateDataSource` returns 200; `ListDataSources` returns `DataSourceSummary`)
* `GET/PATCH/DELETE /v2/domains/{domainIdentifier}/data-sources/{identifier}` (deletion cleans up historical runs and returns 200)
* `POST/GET /v2/domains/{domainIdentifier}/data-sources/{identifier}/runs` (`StartDataSourceRun` creates/revises assets by `externalIdentifier` with optional `publishOnImport`; `ListDataSourceRuns`)
* `GET /v2/domains/{domainIdentifier}/data-source-runs/{identifier}` (`GetDataSourceRun`)

### 5. SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant APIs
* **SubscriptionTarget** (bound to a consumer `Environment`):
  * `POST /v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets` (`CreateSubscriptionTarget`, 201)
  * `GET /v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets` (`ListSubscriptionTargets`, 200)
  * `GET / PATCH / DELETE /v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}` (blocks deletion while active `SubscriptionGrant`s exist)
* **SubscriptionRequest** (consumer request → producer approval workflow):
  * `POST /v2/domains/{domainIdentifier}/subscription-requests` (`CreateSubscriptionRequest`, verifies target `Asset` or `DataProduct` listing is `ACTIVE`, blocks self-subscription, prevents duplicate `PENDING` requests and duplicate `APPROVED` subscriptions, initial status `PENDING`, 201)
  * `GET /v2/domains/{domainIdentifier}/subscription-requests` (`ListSubscriptionRequests`, `?approverProjectId=&owningProjectId=&subscribedListingId=&status=`)
  * `GET / PATCH / DELETE /v2/domains/{domainIdentifier}/subscription-requests/{identifier}` (only `PENDING` requests can be updated or deleted)
  * `PUT /v2/domains/{domainIdentifier}/subscription-requests/{identifier}/accept` (`AcceptSubscriptionRequest`, validates and persists `assetScopes.filterIds`, transitions to `ACCEPTED`, provisions `Subscription(APPROVED)`, and auto-issues single-asset or multi-asset `DataProduct` `SubscriptionGrant(COMPLETED/GRANTED)` for matching `AUTOMATIC` `SubscriptionTarget`s, 200)
  * `PUT /v2/domains/{domainIdentifier}/subscription-requests/{identifier}/reject` (`RejectSubscriptionRequest`, transitions to `REJECTED`, 200)
* **Subscription** (active subscription management):
  * `GET /v2/domains/{domainIdentifier}/subscriptions` (`ListSubscriptions`, `?owningProjectId=&approverProjectId=&subscribedListingId=&subscriptionRequestIdentifier=&status=`)
  * `PUT /v2/domains/{domainIdentifier}/subscriptions/{identifier}/cancel` (`CancelSubscription`, `APPROVED -> CANCELLED`, revokes linked `SubscriptionGrant`s, 200)
  * `PUT /v2/domains/{domainIdentifier}/subscriptions/{identifier}/revoke` (`RevokeSubscription`, `APPROVED -> REVOKED`, revokes linked `SubscriptionGrant`s unless `retainPermissions=true`, 200)
* **SubscriptionGrant** (actual permission provisioning & status callbacks):
  * `POST /v2/domains/{domainIdentifier}/subscription-grants` (`CreateSubscriptionGrant`, validates `Environment`, `SubscriptionTarget`, `APPROVED` `Subscription`, and `applicableAssetTypes`, propagates approved `assetScopes` onto `SubscribedAsset`s; `MANUAL` mode starts `GRANT_PENDING`, `AUTOMATIC` starts `GRANTED`, 200)
  * `GET /v2/domains/{domainIdentifier}/subscription-grants` (`ListSubscriptionGrants`, `?environmentId=&subscriptionId=&subscriptionTargetId=&subscribedListingId=`, 200)
  * `GET /v2/domains/{domainIdentifier}/subscription-grants/{identifier}` (`GetSubscriptionGrant`, 200)
  * `PATCH /v2/domains/{domainIdentifier}/subscription-grants/{identifier}/status/{assetIdentifier}` (`UpdateSubscriptionGrantStatus`, updates per-asset grant status/failure reason and recalculates `overallStatus`, 200)
  * `DELETE /v2/domains/{domainIdentifier}/subscription-grants/{identifier}` (`DeleteSubscriptionGrant`, 200)

### 6. Asynchronous Control Plane & Notifications
* `GET /v2/domains/{domainIdentifier}/notifications` (`ListNotifications`, `?type=EVENT|TASK&taskStatus=ACTIVE|INACTIVE&subjects=&afterTimestamp=&beforeTimestamp=&maxResults=&nextToken=`, returns notifications sorted newest-first, 200)
* Background worker (`com.example.handler.AsyncControlPlaneWorker::handleRequest`) processes SQS batches with `SQSBatchResponse` partial batch failure reporting and idempotent state guards.

---

## 💻 Developer Guide

### End-to-End Production & Consumption Flow
```text
[Producer Project]
  Environment -> DataSource -> DataSourceRun -> Asset(REV#1..N) [+ AssetFilter]
                                                      │                 │
                                                      ├─(Optional)──► DataProduct(REV#1..N)
                                                      ▼                 ▼
                                               --(PUBLISH)--> Listing(ACTIVE)
                                                                     │
                                                      SearchListings / GetListing
                                                                     ▼
[Consumer Project]
  Environment -> SubscriptionTarget        CreateSubscriptionRequest(PENDING) ◄────┘
                        │                           │
                        │              Accept(+assetScopes) / Reject
                        │                           │ (Accept)
                        │                           ▼
                        │                 Subscription(APPROVED) -> Cancel / Revoke
                        │                           │
                        └─────────► SubscriptionGrant(GRANTED / GRANT_PENDING / REVOKED)
                                     (AUTOMATIC auto-provision | MANUAL + Status callback)
```

* **`DeleteProject` Deletion Guards**: Unless `skipDeletionCheck=true`, blocks deletion when the project owns any `APPROVED` Subscription, `PENDING` SubscriptionRequest, `SubscriptionTarget`, `DataSource`, `Environment`, `EnvironmentProfile`, `DataProduct`, `Asset`, `Glossary`, `AssetType`, or `FormType`.
* **`DeleteDomain?cascadeDelete=true` Cascade Order**: `SubscriptionGrant → Subscription → SubscriptionRequest → SubscriptionTarget → DataSourceRun → DataSource → DataProduct (all revisions) → AssetFilter → Asset (all revisions) → GlossaryTerm → Glossary → AssetType → FormType → Environment → EnvironmentProfile → ProjectMembership → Project → DomainUnit → UserProfile → Notification → Domain`.
