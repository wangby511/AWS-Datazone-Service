# ☁️ AWS DataZone 模拟服务 (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB-yellow)](https://aws.amazon.com/)

这是一个基于 AWS Lambda 和 DynamoDB 构建的后端服务，对照 [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html) 模拟核心资源管理功能。当前完整覆盖**数据生产侧与消费侧闭环**：**Domain → Project → EnvironmentProfile → Environment → DataSource / DataSourceRun → Asset / Listing / Search → SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant**（共 56 条 `/v2` RESTful 路由，11 张 DynamoDB 表）。

## 📚 目录
- [架构设计](#-架构设计)
- [快速开始](#-快速开始)
- [API 文档](#-api-文档)
  - [1. Domain & Project](#1-domain--project-接口)
  - [2. EnvironmentProfile & Environment](#2-environmentprofile--environment-接口)
  - [3. Asset / Listing / Search](#3-asset--listing--search-接口)
  - [4. DataSource / DataSourceRun](#4-datasource--datasourcerun-接口)
  - [5. SubscriptionTarget / SubscriptionRequest / Subscription / SubscriptionGrant](#5-subscriptiontarget--subscriptionrequest--subscription--subscriptiongrant-接口)
- [开发指南](#-开发指南)

## 🏗 架构设计

* **契约层 (Spec-First / Smithy 2.0)**: `smithy/model/*.smithy` 使用 AWS 标准 `restJson1` + `@cors` + `@aws.apigateway#integration` 定义全部 56 条 DataZone API，作为唯一事实来源。执行 `mvn clean package` 时在 `generate-resources` 阶段自动校验模型并生成带 API Gateway 扩展的 OpenAPI 3.0 文件（`target/smithy/openapi/openapi/DataZoneService.openapi.json`），直接供 CDK `SpecRestApi` 消费（Smithy 仅作为 Maven 插件依赖，不会打入 Lambda Fat Jar）。
* **计算层**: AWS Lambda (Java 17) 接收 API Gateway 代理请求。
* **分发层**: `EnvironmentDispatcher` + Trie 路由器 `RouteRouter` 统一分发 56 条 `/v2` 路由（同时支持 `SpecRestApi` 显式模板路由 O(1) 命中与 `{proxy+}` 动态路径解析），单测强制校验 Smithy 模型与 Java 路由 1-to-1 一致，输出 AWS 风格 JSON 响应与 `x-amzn-ErrorType` 错误头。
* **存储层** (11 张 DynamoDB 表，Enhanced Client v2):
    * **Domain** (`DOMAIN_TABLE_NAME`): PK `id`
    * **Project** (`PROJ_TABLE_NAME`): PK `id`, GSI `by-domain` (`domainId`)
    * **EnvironmentProfile** (`ENV_PROFILE_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`
    * **Environment** (`ENV_TABLE_NAME`): PK `id`, GSIs `by-domain`, `by-project`, `by-profile`
    * **Asset** (`ASSET_TABLE_NAME`): 复合主键 `id` + `revisionKey` (`LATEST` / `REV#<n>`), GSIs `by-domain`, `by-project`, `by-external-id`, `by-listing-id`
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

### 1. Domain & Project 接口
* `POST /v2/domains` (`CreateDomain`, 201) · `GET /v2/domains` (`ListDomains`, `?status=`)
* `GET /v2/domains/{domainIdentifier}` (`GetDomain`) · `PUT` (`UpdateDomain`) · `DELETE` (`DeleteDomain`, `?skipDeletionCheck=` / `?cascadeDelete=`, 202)
* `POST /v2/domains/{domainIdentifier}/projects` (`CreateProject`, 201) · `GET` (`ListProjects`, `?name=`)
* `GET /v2/domains/{domainIdentifier}/projects/{identifier}` (`GetProject`) · `PATCH` (`UpdateProject`) · `DELETE` (`DeleteProject`, `?skipDeletionCheck=`, 202)

### 2. EnvironmentProfile & Environment 接口
* `POST/GET /v2/domains/{domainIdentifier}/environment-profiles` · `GET/PUT/DELETE .../environment-profiles/{identifier}`
* `POST/GET /v2/domains/{domainIdentifier}/environments`（兼容 V1 `environmentProfileIdentifier` 与 V2 `environmentConfigurationId`）
* `GET/PATCH/DELETE /v2/domains/{domainIdentifier}/environments/{identifier}`（删除前校验无关联 `DataSource`、`SubscriptionTarget` 与活跃 `SubscriptionGrant`）

### 3. Asset / Listing / Search 接口
* `POST /v2/domains/{domainIdentifier}/assets` (`CreateAsset`, 201)
* `GET /v2/domains/{domainIdentifier}/assets/{identifier}` (`GetAsset`, `?revision=`)
* `POST /v2/domains/{domainIdentifier}/assets/{identifier}/revisions` (`CreateAssetRevision`, 201)
* `DELETE /v2/domains/{domainIdentifier}/assets/{identifier}` (`DeleteAsset`, 拦截 `ACTIVE` Listing 与 `APPROVED` Subscription，清理全部 Revision, 204)
* `POST /v2/domains/{domainIdentifier}/search` (`Search`, 返回标准 `AssetItem`)
* `POST /v2/domains/{domainIdentifier}/listings/change-set` (`CreateListingChangeSet`, `PUBLISH` / `UNPUBLISH`, 200)
* `POST /v2/domains/{domainIdentifier}/listings/search` (`SearchListings`, 仅返回公开目录中 `ACTIVE` 的 Listing, 200)
* `GET /v2/domains/{domainIdentifier}/listings/{identifier}` (`GetListing`, `?listingRevision=`, 200)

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

* **`DeleteProject` 删除保护**：非 `skipDeletionCheck=true` 时拦截 `APPROVED` Subscription、`PENDING` SubscriptionRequest、`SubscriptionTarget`、`DataSource`、`Environment`、`EnvironmentProfile` 与 `Asset`。
* **`DeleteDomain?cascadeDelete=true` 级联删除顺序**：`SubscriptionGrant → Subscription → SubscriptionRequest → SubscriptionTarget → DataSourceRun → DataSource → Asset(全部 Revision) → Environment → EnvironmentProfile → Project → Domain`。
