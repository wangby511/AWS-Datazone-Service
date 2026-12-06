# ☁️ AWS DataZone 模拟服务 (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB-yellow)](https://aws.amazon.com/)

这是一个基于 AWS Lambda 和 DynamoDB 构建的后端服务，对照 [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html) 模拟核心资源管理功能。当前完整覆盖**多租户权限治理 + 数据目录 Schema/术语表治理 + 数据生产与消费闭环**：**Domain / DomainUnit / UserProfile → Project / ProjectMembership → FormType / AssetType / Glossary / GlossaryTerm → EnvironmentProfile → Environment → DataSource / DataSourceRun → Asset / Listing / Search → SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant**（共 86 条 `/v2` RESTful 路由，18 张 DynamoDB 表）。

## 📚 目录
- [架构设计](#-架构设计)
- [快速开始](#-快速开始)
- [API 文档](#-api-文档)
  - [1. Domain / DomainUnit / UserProfile / ProjectMembership](#1-domain--domainunit--userprofile--project--membership-接口)
  - [2. EnvironmentProfile & Environment](#2-environmentprofile--environment-接口)
  - [3. Asset / Listing / Search / FormType / AssetType / Glossary](#3-asset--listing--search--formtype--assettype--glossary-接口)
  - [4. DataSource / DataSourceRun](#4-datasource--datasourcerun-接口)
  - [5. SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant](#5-subscriptiontarget--subscriptionrequest--subscription--subscriptiongrant-接口)
- [开发指南](#-开发指南)

## 🏗 架构设计

* **契约层 (Spec-First / Smithy 2.0)**: `smithy/model/*.smithy` 使用 AWS 标准 `restJson1` + `@cors` + `@aws.apigateway#integration` 定义全部 86 条 DataZone API，作为唯一事实来源。执行 `mvn clean package` 时在 `generate-resources` 阶段自动校验模型并生成带 API Gateway 扩展的 OpenAPI 3.0 文件（`target/smithy/openapi/openapi/DataZoneService.openapi.json`），直接供 CDK `SpecRestApi` 消费（Smithy 仅作为 Maven 插件依赖，不会打入 Lambda Fat Jar）。
* **计算层**: AWS Lambda (Java 17) 接收 API Gateway 代理请求。
* **分发层**: `EnvironmentDispatcher` + Trie 路由器 `RouteRouter` 统一分发 86 条 `/v2` 路由（同时支持 `SpecRestApi` 显式模板路由 O(1) 命中与 `{proxy+}` 动态路径解析），单测强制校验 Smithy 模型与 Java 路由 1-to-1 一致，输出 AWS 风格 JSON 响应与 `x-amzn-ErrorType` 错误头。
* **多租户鉴权层 (RBAC)**: 通过 `CallerContextUtils`（支持 `x-datazone-user-id` 请求头或 API Gateway IAM SigV4 `requestContext.identity.userArn`，缺省回退 `"SYSTEM"`）与 `AuthorizationUtils` 全面校验 `ProjectMembership` 与级联 `DomainUnit` Owner 权限（拦截 `DEACTIVATED` / `NOT_ASSIGNED` 用户，越权返回 `403 AccessDeniedException`）：
    * `PROJECT_OWNER`：`Update/DeleteProject`、`Create/DeleteProjectMembership`、`Create/Update/DeleteEnvironmentProfile`、`Create/Update/DeleteSubscriptionTarget`、`Accept/RejectSubscriptionRequest`、`CancelSubscription`（消费方）、`RevokeSubscription`（审批方）。
    * `PROJECT_OWNER` / `PROJECT_CONTRIBUTOR`：`Create/Update/DeleteEnvironment`、`Create/DeleteAsset`、`CreateAssetRevision`、`CreateListingChangeSet`、`Create/DeleteFormType`、`Create/DeleteAssetType`、`Create/Update/DeleteGlossary`、`Create/Update/DeleteGlossaryTerm`、`Create/Update/DeleteDataSource`、`StartDataSourceRun`、`CreateSubscriptionRequest`、`Create/DeleteSubscriptionGrant`。
    * `DomainUnit` Owner（自身或任一祖先单元 Owner 继承管理权）：`Create/Update/DeleteDomainUnit`、`Add/RemoveEntityOwner`。
* **数据目录 Schema & 业务术语表治理**: 通过 `FormSchemaValidator` 与 `CatalogGovernanceUtils` 解析 `FormType.model.smithy` DSL，并在 `CreateAsset` / `CreateAssetRevision` / `CreateProject` / `UpdateProject` 时实时校验必填 Form、`@required` 字段、JSON 字段类型与未声明字段，同时强制校验 `GlossaryTerm` 存在性与 `ENABLED` 状态。
* **存储层** (18 张 DynamoDB 表，Enhanced Client v2):
    * **Domain** (`DOMAIN_TABLE_NAME`): PK `id`
    * **DomainUnit** (`DOMAIN_UNIT_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-parent`
    * **UserProfile** (`USER_PROFILE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-user-key`
    * **Project** (`PROJ_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-domain-unit`
    * **ProjectMembership** (`PROJECT_MEMBERSHIP_TABLE_NAME`): 复合主键 `projectId` + `memberKey`, GSIs `by-domain`, `by-member`
    * **EnvironmentProfile** (`ENV_PROFILE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`
    * **Environment** (`ENV_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`, `by-profile`
    * **Asset** (`ASSET_TABLE_NAME`): 复合主键 `id` + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`, `by-external-id`, `by-listing-id`
    * **FormType** (`FORM_TYPE_TABLE_NAME`): 复合主键 `typeKey` (`<domainId>#<name>`) + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`
    * **AssetType** (`ASSET_TYPE_TABLE_NAME`): 复合主键 `typeKey` (`<domainId>#<name>`) + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`
    * **Glossary** (`GLOSSARY_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`
    * **GlossaryTerm** (`GLOSSARY_TERM_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-glossary`
    * **DataSource** (`DATA_SOURCE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`, `by-environment`
    * **DataSourceRun** (`DATA_SOURCE_RUN_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-data-source`
    * **SubscriptionTarget** (`SUBSCRIPTION_TARGET_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-environment`, `by-project`
    * **SubscriptionRequest** (`SUBSCRIPTION_REQUEST_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-approver-project`, `by-requester-project`
    * **Subscription** (`SUBSCRIPTION_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-listing`, `by-owning-project`, `by-approver-project`
    * **SubscriptionGrant** (`SUBSCRIPTION_GRANT_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-subscription`, `by-target`, `by-environment`

## 🚀 快速开始

```bash
mvn clean package   # 编译 + 运行全部单元测试 + 打包 Fat Jar
mvn clean test      # 仅运行单元测试
```

---

## 📖 API 文档

### 1. Domain / DomainUnit / UserProfile / Project / Membership 接口
* **Domain**: `POST /v2/domains` (`CreateDomain`, 自动创建根 `DomainUnit`, 201) · `GET /v2/domains` (`ListDomains`, `?status=`) · `GET/PUT/DELETE /v2/domains/{domainIdentifier}` (`?skipDeletionCheck=` / `?cascadeDelete=`, 202)
* **DomainUnit & EntityOwner**（最多 5 层组织树，对齐 AWS DataZone 服务配额）:
  * `POST /v2/domains/{domainIdentifier}/domain-units` (`CreateDomainUnit`, 201) · `GET .../domain-units?parentDomainUnitIdentifier=` (`ListDomainUnitsForParent`, 200)
  * `GET / PUT / DELETE /v2/domains/{domainIdentifier}/domain-units/{identifier}`（禁止删除根单元、含子单元或含 Project 的单元）
  * `POST .../entities/{entityType}/{entityIdentifier}/addOwner` (201) · `POST .../removeOwner`（禁止移除根单元最后一位 Owner, 204） · `GET .../owners` (200)
* **UserProfile**:
  * `POST /v2/domains/{domainIdentifier}/user-profiles` (`CreateUserProfile`, 201) · `GET / PUT .../user-profiles/{userIdentifier}`（支持按 `id` 或原始 IAM ARN / 用户名查询；禁止将项目唯一 `PROJECT_OWNER` 置为 `DEACTIVATED` / `NOT_ASSIGNED`） · `POST .../search-user-profiles` (`SearchUserProfiles`, 200)
* **Project & ProjectMembership**:
  * `POST /v2/domains/{domainIdentifier}/projects` (`CreateProject`, 校验 `domainUnitId` 并自动将认证创建者设为初始 `PROJECT_OWNER`, 201) · `GET .../projects` (`?name=&userIdentifier=&groupIdentifier=`) · `GET/PATCH/DELETE .../projects/{identifier}`
  * `POST .../projects/{identifier}/createMembership` (200) · `POST .../projects/{identifier}/deleteMembership`（拦截移除最后一位 `PROJECT_OWNER`, 204） · `GET .../projects/{identifier}/memberships` (200)

### 2. EnvironmentProfile & Environment 接口
* `POST/GET /v2/domains/{domainIdentifier}/environment-profiles` · `GET/PUT/DELETE .../environment-profiles/{identifier}`
* `POST/GET /v2/domains/{domainIdentifier}/environments`（兼容 V1 `environmentProfileIdentifier` 与 V2 `environmentConfigurationId`）
* `GET/PATCH/DELETE /v2/domains/{domainIdentifier}/environments/{identifier}`（删除前校验无关联 `DataSource`、`SubscriptionTarget` 与活跃 `SubscriptionGrant`）

### 3. Asset / Listing / Search / FormType / AssetType / Glossary 接口
* **Asset / Listing / Search**:
  * `POST /v2/domains/{domainIdentifier}/assets` (`CreateAsset`, 实时校验 `AssetType` 必填 Form、`FormType` Smithy Schema 与 `GlossaryTerm` 状态, 201)
  * `GET /v2/domains/{domainIdentifier}/assets/{identifier}` (`GetAsset`, `?revision=`)
  * `POST /v2/domains/{domainIdentifier}/assets/{identifier}/revisions` (`CreateAssetRevision`, 实时 Schema + GlossaryTerm 校验, 201)
  * `DELETE /v2/domains/{domainIdentifier}/assets/{identifier}` (`DeleteAsset`, 拦截 `ACTIVE` Listing 与 `APPROVED` Subscription，清理全部 Revision, 204)
  * `POST /v2/domains/{domainIdentifier}/search` (`Search`, 支持 `ASSET` / `GLOSSARY` / `GLOSSARY_TERM` 全部 3 种 `searchScope`)
  * `POST /v2/domains/{domainIdentifier}/listings/change-set` (`CreateListingChangeSet`, `PUBLISH` / `UNPUBLISH`, 200)
  * `POST /v2/domains/{domainIdentifier}/listings/search` (`SearchListings`, 仅返回公开目录中 `ACTIVE` 的 Listing, 200)
  * `GET /v2/domains/{domainIdentifier}/listings/{identifier}` (`GetListing`, `?listingRevision=`, 200)
* **FormType / AssetType / SearchTypes**:
  * `POST /v2/domains/{domainIdentifier}/form-types` (`CreateFormType`, 解析校验 Smithy DSL、支持同项目版本自增, 201) · `GET/DELETE .../form-types/{formTypeIdentifier}`（支持内置 `amazon.datazone.*` 托管类型读取；删除前拦截被 `AssetType`/`Asset` 引用的 FormType）
  * `POST /v2/domains/{domainIdentifier}/asset-types` (`CreateAssetType`, 校验所引用 `FormType` 存在且 `ENABLED`, 支持版本自增, 201) · `GET/DELETE .../asset-types/{identifier}`（删除前拦截被 `Asset` 使用的 AssetType）
  * `POST /v2/domains/{domainIdentifier}/types-search` (`SearchTypes`, 支持 `ASSET_TYPE` / `FORM_TYPE` 与 `managed=true|false`)
* **Glossary / GlossaryTerm**:
  * `POST /v2/domains/{domainIdentifier}/glossaries` (`CreateGlossary`, 201) · `GET/PATCH/DELETE .../glossaries/{identifier}`（删除前要求状态为 `DISABLED` 且无子 `GlossaryTerm`, 204）
  * `POST /v2/domains/{domainIdentifier}/glossary-terms` (`CreateGlossaryTerm`, 校验 `termRelations` 目标存在, 201) · `GET/PATCH/DELETE .../glossary-terms/{identifier}`（拦截自引用；删除前要求 `DISABLED` 且无 `Asset` 关联, 204）

### 4. DataSource / DataSourceRun 接口
* `POST/GET /v2/domains/{domainIdentifier}/data-sources` (`CreateDataSource` 返回 200，`ListDataSources` 返回 `DataSourceSummary`)
* `GET/PATCH/DELETE /v2/domains/{domainIdentifier}/data-sources/{identifier}`（删除清理历史 Run 并返回 200）
* `POST/GET /v2/domains/{domainIdentifier}/data-sources/{identifier}/runs` (`StartDataSourceRun` 按 `externalIdentifier` 自动创建/更新 Asset Revision 与 `publishOnImport`、`ListDataSourceRuns`)
* `GET /v2/domains/{domainIdentifier}/data-source-runs/{identifier}` (`GetDataSourceRun`)

### 5. SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant 接口
* **SubscriptionTarget**（绑定消费者 Environment）:
  * `POST /v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets` (`CreateSubscriptionTarget`, 201)
  * `GET /v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets` (`ListSubscriptionTargets`, 200)
  * `GET / PATCH / DELETE /v2/domains/{domainIdentifier}/environments/{identifier}/subscription-targets/{targetIdentifier}`（删除前拦截活跃 `SubscriptionGrant`）
* **SubscriptionRequest**（消费者申请 → 生产者审批流）:
  * `POST /v2/domains/{domainIdentifier}/subscription-requests` (`CreateSubscriptionRequest`, 校验目标 Listing 为 `ACTIVE`、禁止自订阅、拦截重复 `PENDING` 申请与重复 `APPROVED` 订阅, 状态 `PENDING`, 201)
  * `GET /v2/domains/{domainIdentifier}/subscription-requests` (`ListSubscriptionRequests`, `?approverProjectId=&owningProjectId=&subscribedListingId=&status=`)
  * `GET / PATCH / DELETE /v2/domains/{domainIdentifier}/subscription-requests/{identifier}`（仅 `PENDING` 允许更新或删除）
  * `PUT /v2/domains/{domainIdentifier}/subscription-requests/{identifier}/accept` (`AcceptSubscriptionRequest`, 置为 `ACCEPTED`、创建 `Subscription(APPROVED)`，并为匹配 `applicableAssetTypes` 且 `subscriptionGrantCreationMode=AUTOMATIC` 的消费者 `SubscriptionTarget` 自动签发 `SubscriptionGrant(COMPLETED/GRANTED)`, 200)
  * `PUT /v2/domains/{domainIdentifier}/subscription-requests/{identifier}/reject` (`RejectSubscriptionRequest`, 置为 `REJECTED`, 200)
* **Subscription**（生效订阅管理）:
  * `GET /v2/domains/{domainIdentifier}/subscriptions` (`ListSubscriptions`, `?owningProjectId=&approverProjectId=&subscribedListingId=&subscriptionRequestIdentifier=&status=`)
  * `PUT /v2/domains/{domainIdentifier}/subscriptions/{identifier}/cancel` (`CancelSubscription`, `APPROVED -> CANCELLED`，同步将关联 `SubscriptionGrant` 置为 `REVOKED`, 200)
  * `PUT /v2/domains/{domainIdentifier}/subscriptions/{identifier}/revoke` (`RevokeSubscription`, `APPROVED -> REVOKED`，除非 `retainPermissions=true` 否则同步撤销关联 `SubscriptionGrant`, 200)
* **SubscriptionGrant**（实际权限授权与状态回调）:
  * `POST /v2/domains/{domainIdentifier}/subscription-grants` (`CreateSubscriptionGrant`, 校验 `Environment`、`SubscriptionTarget`、`APPROVED` Subscription 与 `applicableAssetTypes`, `MANUAL` 模式初始 `GRANT_PENDING` / `AUTOMATIC` 初始 `GRANTED`, 200)
  * `GET /v2/domains/{domainIdentifier}/subscription-grants` (`ListSubscriptionGrants`, `?environmentId=&subscriptionId=&subscriptionTargetId=&subscribedListingId=`, 200)
  * `GET /v2/domains/{domainIdentifier}/subscription-grants/{identifier}` (`GetSubscriptionGrant`, 200)
  * `PATCH /v2/domains/{domainIdentifier}/subscription-grants/{identifier}/status/{assetIdentifier}` (`UpdateSubscriptionGrantStatus`, 更新资产授权状态/失败原因并自动汇总 `overallStatus`, 200)
  * `DELETE /v2/domains/{domainIdentifier}/subscription-grants/{identifier}` (`DeleteSubscriptionGrant`, 200)

---

## 💻 开发指南

### 完整生产 + 消费链路与级联删除顺序
```text
[Producer Project]
  Environment -> DataSource -> DataSourceRun -> Asset(REV#1..N) --(PUBLISH)--> Listing(ACTIVE)
                                                                                   │
                                                                    SearchListings / GetListing
                                                                                   ▼
[Consumer Project]
  Environment -> SubscriptionTarget        CreateSubscriptionRequest(PENDING) ◄────┘
                        │                           │
                        │              Accept / Reject SubscriptionRequest
                        │                           │ (Accept)
                        │                           ▼
                        │                 Subscription(APPROVED) -> Cancel / Revoke
                        │                           │
                        └─────────► SubscriptionGrant(GRANTED / GRANT_PENDING / REVOKED)
                                     (AUTOMATIC 自动签发 | MANUAL 手动创建 + Status 回调)
```

* **`DeleteProject` 删除保护**：非 `skipDeletionCheck=true` 时拦截 `APPROVED` Subscription、`PENDING` SubscriptionRequest、`SubscriptionTarget`、`DataSource`、`Environment`、`EnvironmentProfile`、`Asset`、`Glossary`、`AssetType` 与 `FormType`。
* **`DeleteDomain?cascadeDelete=true` 级联删除顺序**：`SubscriptionGrant → Subscription → SubscriptionRequest → SubscriptionTarget → DataSourceRun → DataSource → Asset(全部 Revision) → GlossaryTerm → Glossary → AssetType → FormType → Environment → EnvironmentProfile → ProjectMembership → Project → DomainUnit → UserProfile → Domain`。
