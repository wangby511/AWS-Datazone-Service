# ☁️ AWS DataZone 模拟服务 (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB-yellow)](https://aws.amazon.com/)

这是一个基于 AWS Lambda 和 DynamoDB 构建的后端服务，对照 [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html) 模拟核心资源管理功能。当前完整覆盖 **Domain → Project → EnvironmentProfile → Environment → DataSource / DataSourceRun → Asset / Listing / Search** 的 `/v2` RESTful 契约与跨资源逻辑关系。

## 📚 目录
- [架构设计](#-架构设计)
- [快速开始](#-快速开始)
- [API 文档](#-api-文档)
  - [1. Domain 接口](#1-domain-接口)
  - [2. Project 接口](#2-project-接口)
  - [3. EnvironmentProfile 接口](#3-environmentprofile-接口)
  - [4. Environment 接口](#4-environment-接口)
  - [5. Asset / Listing / Search 接口](#5-asset--listing--search-接口)
  - [6. DataSource / DataSourceRun 接口](#6-datasource--datasourcerun-接口)
- [开发指南](#-开发指南)

## 🏗 架构设计

* **计算层**: AWS Lambda (Java 17) 接收 API Gateway 代理请求。
* **分发层**: `EnvironmentDispatcher` 根据 `/v2` Resource Path 和 HTTP Method 路由到对应 `RouteHandler`（共 34 条路由），统一配置 Jackson (`NON_NULL`) 与 AWS 风格 JSON 错误响应 (`Content-Type: application/json`、`x-amzn-ErrorType`)。
* **存储层**: Amazon DynamoDB (AWS SDK v2 Enhanced Client)：
    * **Domain 表** (`DOMAIN_TABLE_NAME`): PK `id`。
    * **Project 表** (`PROJ_TABLE_NAME`): PK `id`，GSI `by-domain` (`domainId`)。
    * **EnvironmentProfile 表** (`ENV_PROFILE_TABLE_NAME`): PK `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)。
    * **Environment 表** (`ENV_TABLE_NAME`): PK `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)、`by-profile` (`environmentProfileId`)。
    * **Asset 表** (`ASSET_TABLE_NAME`): 复合主键 `id` + `revisionKey`（`LATEST` 与不可变 `REV#<n>`），GSIs `by-domain` (`domainId` + `revisionKey`)、`by-project` (`owningProjectId` + `revisionKey`)、`by-external-id` (`externalIdKey` + `revisionKey`)。
    * **DataSource 表** (`DATA_SOURCE_TABLE_NAME`): PK `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)、`by-environment` (`environmentId`，稀疏 GSI 兼容 V2 `connectionId` 模式)。
    * **DataSourceRun 表** (`DATA_SOURCE_RUN_TABLE_NAME`): PK `id`，GSIs `by-domain` (`domainId`)、`by-data-source` (`dataSourceId`)。

## 🚀 快速开始

### 先决条件
* Java JDK 17+
* Apache Maven 3.8+

### 构建与测试
```bash
mvn clean package
```
> 构建成功后，`target/` 目录下会生成 `aws-datazone-api-1.0-SNAPSHOT.jar`。仅运行单测可执行 `mvn clean test`。

---

## 📖 API 文档

### 1. Domain 接口
**Base Path:** `/v2/domains`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | `CreateDomain` | **Resp (201):** `{ "id": "dzd-...", "arn": "...", "rootDomainUnitId": "...", "portalUrl": "...", "status": "AVAILABLE", ... }` |
| **GET** | `/` | `ListDomains` | **Params:** `?status=AVAILABLE&maxResults=10&nextToken=...` (`maxResults`: `1-50`) |
| **GET** | `/{domainIdentifier}` | `GetDomain` | **Resp (200):** Domain 详情 |
| **PUT** | `/{domainIdentifier}` | `UpdateDomain` | **Body:** `{ "name?", "description?", "domainExecutionRole?", "serviceRole?", "clientToken?" }` |
| **DELETE** | `/{domainIdentifier}` | `DeleteDomain` | **Params:** `?skipDeletionCheck=true` 或 `?cascadeDelete=true`（互斥）<br>**Resp (202):** `{ "status": "DELETING" }` |

### 2. Project 接口
**Base Path:** `/v2/domains/{domainIdentifier}/projects`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | `CreateProject` | **Resp (201):** `{ "id": "...", "domainId": "dzd-...", "projectStatus": "ACTIVE", ... }` |
| **GET** | `/` | `ListProjects` | **Params:** `?name=...&maxResults=10&nextToken=...` |
| **GET** | `/{identifier}` | `GetProject` | **Resp (200):** Project 详情 |
| **PATCH** | `/{identifier}` | `UpdateProject` | **Body:** `{ "name?", "description?", "glossaryTerms?" }` |
| **DELETE** | `/{identifier}` | `DeleteProject` | **Params:** `?skipDeletionCheck=true|false`；**Resp (202)** |

### 3. EnvironmentProfile 接口
**Base Path:** `/v2/domains/{domainIdentifier}/environment-profiles`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | `CreateEnvironmentProfile` | **Body:** `{ "name", "projectIdentifier", "environmentBlueprintIdentifier", "awsAccountId?", "awsAccountRegion?", "userParameters?" }` |
| **GET** | `/` | `ListEnvironmentProfiles` | **Params:** `?projectIdentifier=&environmentBlueprintIdentifier=&awsAccountId=&awsAccountRegion=&name=&maxResults=10&nextToken=` |
| **GET** | `/{identifier}` | `GetEnvironmentProfile` | **Resp (200):** Profile 详情 |
| **PUT** | `/{identifier}` | `UpdateEnvironmentProfile` | **Resp (200):** 更新后的 Profile |
| **DELETE** | `/{identifier}` | `DeleteEnvironmentProfile` | **Resp (204):** 存在关联 Environment 时返回 `409` |

### 4. Environment 接口
**Base Path:** `/v2/domains/{domainIdentifier}/environments`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | `CreateEnvironment` | **Body:** `{ "name", "projectIdentifier", "environmentProfileIdentifier?" (V1) / "environmentConfigurationId?" (V2), ... }` |
| **GET** | `/` | `ListEnvironments` | **Params:** `?projectIdentifier=&environmentProfileIdentifier=&environmentBlueprintIdentifier=&awsAccountId=&awsAccountRegion=&provider=&status=&name=&maxResults=10&nextToken=` |
| **GET** | `/{identifier}` | `GetEnvironment` | **Resp (200):** Environment 详情 |
| **PATCH** | `/{identifier}` | `UpdateEnvironment` | **Resp (200):** 更新后的 Environment |
| **DELETE** | `/{identifier}` | `DeleteEnvironment` | **Resp (204):** 存在关联 DataSource 时返回 `409 ConflictException` |

### 5. Asset / Listing / Search 接口
**Base Path:** `/v2/domains/{domainIdentifier}`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/assets` | `CreateAsset` | **Resp (201):** 写入 `REV#1` 与 `LATEST`，含 `formsOutput` / `readOnlyFormsOutput` |
| **GET** | `/assets/{identifier}` | `GetAsset` | **Params:** `?revision=1`（可选，默认 `LATEST`）；`listing` 仅含 `{ listingId, listingStatus }` |
| **POST** | `/assets/{identifier}/revisions` | `CreateAssetRevision` | **Resp (201):** 递增不可变 `revision` |
| **DELETE** | `/assets/{identifier}` | `DeleteAsset` | **Resp (204):** 删除全部 Revision；若存在 `ACTIVE` Listing 返回 `409` |
| **POST** | `/listings/change-set` | `CreateListingChangeSet` | **Body:** `{ "action": "PUBLISH|UNPUBLISH", "entityType": "ASSET", "entityIdentifier", "entityRevision?" }`；**Resp (200)** |
| **POST** | `/search` | `Search` | **Resp (200):** `{ "items": [{ "assetItem": { "identifier": "...", ... } }], "nextToken", "totalMatchCount" }` |

### 6. DataSource / DataSourceRun 接口
**Base Path:** `/v2/domains/{domainIdentifier}`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/data-sources` | `CreateDataSource` | **Body:** `{ "name", "projectIdentifier", "type", "environmentIdentifier?" (V1) / "connectionIdentifier?" (V2), "publishOnImport?", "enableSetting?", "configuration?", "assetFormsInput?", "schedule?", "recommendation?" }`<br>**Resp (200):** 对齐官方返回 `200 OK` |
| **GET** | `/data-sources` | `ListDataSources` | **Params:** `?projectIdentifier=&environmentIdentifier=&connectionIdentifier=&type=&status=&name=&maxResults=10&nextToken=`<br>**Resp (200):** `DataSourceSummary` 列表（`dataSourceId`） |
| **GET** | `/data-sources/{identifier}` | `GetDataSource` | **Resp (200):** DataSource 详情 |
| **PATCH** | `/data-sources/{identifier}` | `UpdateDataSource` | **Resp (200):** 更新后的 DataSource |
| **DELETE** | `/data-sources/{identifier}` | `DeleteDataSource` | **Resp (200):** 清理历史 `DataSourceRun` 并返回被删 DataSource 摘要（已导入的 `Asset` 仍归属 Project） |
| **POST** | `/data-sources/{identifier}/runs` | `StartDataSourceRun` | **Body:** `{ "clientToken?", "simulatedAssets?" }`；按 `externalIdentifier` 幂等创建/更新 Asset Revision（支持 `readOnlyFormsOutput` 与 `publishOnImport` 自动发布 Listing）并刷新 DataSource `lastRun*` 统计；**Resp (200)** |
| **GET** | `/data-sources/{identifier}/runs` | `ListDataSourceRuns` | **Params:** `?status=&maxResults=10&nextToken=` |
| **GET** | `/data-source-runs/{identifier}` | `GetDataSourceRun` | **Resp (200):** DataSourceRun 详情（含 `runStatisticsForAssets`） |

---

## 💻 开发指南

### 完整资源逻辑与删除依赖链
```text
Domain (AVAILABLE)
 └── Project (ACTIVE, 同 Domain 下名称唯一)
      ├── EnvironmentProfile (同 Domain 下名称唯一)
      ├── Environment (V1 绑 Profile / V2 绑 Config，同 Project 下名称唯一)
      │    └── DataSource (V1 绑 Environment / V2 绑 Connection，同 Project 下名称唯一)
      │         └── DataSourceRun ──(按 externalIdentifier 幂等写入/更新 Asset & publishOnImport)──┐
      └── Asset (直接归属 owningProjectId，不可变 Revision，同 Domain 下 externalIdentifier 唯一) ◄┘
           └── Listing (PUBLISH -> ACTIVE，删除 Asset 前须 UNPUBLISH)
```

* **级联删除顺序（`DeleteDomain?cascadeDelete=true`）**：`DataSourceRun → DataSource → Asset (全量 Revision) → Environment → EnvironmentProfile → Project → Domain`。
* **防孤儿检查**：`DeleteAsset` 拦截 `ACTIVE` Listing；`DeleteEnvironment` 拦截 `DataSource`；`DeleteEnvironmentProfile` 拦截 `Environment`；`DeleteProject` 默认拦截 `DataSource`/`Environment`/`EnvironmentProfile`/`Asset`；`DeleteDomain` 默认拦截全部子资源。
