# ☁️ AWS DataZone 模拟服务 (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB-yellow)](https://aws.amazon.com/)

这是一个基于 AWS Lambda 和 DynamoDB 构建的后端服务，对照 [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html) 模拟核心资源管理功能。当前提供 **Domain**、**Project**、**EnvironmentProfile**、**Environment** 和 **Asset (含 Revision、Listing 发布/下架与 Search)** 的完整 `/v2` RESTful 实现与跨资源关系校验。

## 📚 目录
- [架构设计](#-架构设计)
- [快速开始](#-快速开始)
- [API 文档](#-api-文档)
  - [1. Domain 接口](#1-domain-接口)
  - [2. Project 接口](#2-project-接口)
  - [3. EnvironmentProfile 接口](#3-environmentprofile-接口)
  - [4. Environment 接口](#4-environment-接口)
  - [5. Asset / Listing / Search 接口](#5-asset--listing--search-接口)
- [开发指南](#-开发指南)

## 🏗 架构设计

* **计算层**: AWS Lambda (Java 17) 接收 API Gateway 代理请求。
* **分发层**: `EnvironmentDispatcher` 根据 `/v2` Resource Path 和 HTTP Method 路由到对应 `RouteHandler`，并统一配置 Jackson (`NON_NULL`) 与 AWS 风格 JSON 错误响应 (`Content-Type: application/json`、`x-amzn-ErrorType`)。
* **存储层**: Amazon DynamoDB (AWS SDK v2 Enhanced Client，`@DynamoDbPartitionKey` / `@DynamoDbSortKey` / `@DynamoDbSecondaryPartitionKey` / `@DynamoDbSecondarySortKey` 声明在 getter 方法上)。
    * **Domain 表** (`DOMAIN_TABLE_NAME`): PK `id`。
    * **Project 表** (`PROJ_TABLE_NAME`): PK `id`，GSI `by-domain` (`domainId`)。
    * **EnvironmentProfile 表** (`ENV_PROFILE_TABLE_NAME`): PK `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)。
    * **Environment 表** (`ENV_TABLE_NAME`): PK `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)、`by-profile` (`environmentProfileId`)。
    * **Asset 表** (`ASSET_TABLE_NAME`): 复合主键 `id` + `revisionKey`（`LATEST` 指向最新快照，`REV#<n>` 保存不可变历史版本），GSIs `by-domain` (`domainId` + `revisionKey`)、`by-project` (`owningProjectId` + `revisionKey`)、`by-external-id` (`externalIdKey` + `revisionKey`)。

## 🚀 快速开始

### 先决条件
* Java JDK 17+
* Apache Maven 3.8+

### 构建项目
```bash
mvn clean package
```
> 构建成功后，`target/` 目录下会生成 `aws-datazone-api-1.0-SNAPSHOT.jar`。

### 运行测试
```bash
mvn clean test
```

---

## 📖 API 文档

> 路径参数说明：由于 API Gateway 不允许在同一父路径 `/v2/domains` 下定义两个不同的动态路径参数，单个 Domain 接口与所有嵌套子资源统一使用 `{domainIdentifier}`。

### 1. Domain 接口
**Base Path:** `/v2/domains`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Domain (`CreateDomain`) | **Body:** `{ "name", "description?", "domainExecutionRole", "serviceRole?", "kmsKeyIdentifier?", "clientToken?", "domainVersion?", "tags?" }`<br>**Resp (201):** `{ "id": "dzd-...", "arn": "...", "rootDomainUnitId": "...", "portalUrl": "...", "status": "AVAILABLE", ... }` |
| **GET** | `/` | 查询列表 (`ListDomains`) | **Params:** `?status=AVAILABLE&maxResults=10&nextToken=...` (`maxResults`: `1-50`) |
| **GET** | `/{domainIdentifier}` | 获取详情 (`GetDomain`) | **Resp (200):** Domain 详情；不存在返回 `404` |
| **PUT** | `/{domainIdentifier}` | 更新 Domain (`UpdateDomain`) | **Body:** `{ "name?", "description?", "domainExecutionRole?", "serviceRole?", "clientToken?" }` |
| **DELETE** | `/{domainIdentifier}` | 删除 Domain (`DeleteDomain`) | **Params:** `?skipDeletionCheck=true` 或 `?cascadeDelete=true`（互斥）<br>**Resp (202):** `{ "status": "DELETING" }` |

### 2. Project 接口
**Base Path:** `/v2/domains/{domainIdentifier}/projects`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Project (`CreateProject`) | **Body:** `{ "name", "description?", "glossaryTerms?", "domainUnitId?", "projectProfileId?" }`<br>**Resp (201):** `{ "id": "...", "domainId": "dzd-...", "projectStatus": "ACTIVE", ... }` |
| **GET** | `/` | 查询列表 (`ListProjects`) | **Params:** `?name=...&maxResults=10&nextToken=...` |
| **GET** | `/{identifier}` | 获取详情 (`GetProject`) | **Resp (200):** Project 详情 |
| **PATCH** | `/{identifier}` | 更新 Project (`UpdateProject`) | **Body:** `{ "name?", "description?", "glossaryTerms?" }` |
| **DELETE** | `/{identifier}` | 删除 Project (`DeleteProject`) | **Params:** `?skipDeletionCheck=true|false`<br>**Resp (202):** 空响应体；存在关联 Environment / EnvironmentProfile / Asset 时默认返回 `409` |

### 3. EnvironmentProfile 接口
**Base Path:** `/v2/domains/{domainIdentifier}/environment-profiles`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Profile (`CreateEnvironmentProfile`) | **Body:** `{ "name", "projectIdentifier", "environmentBlueprintIdentifier", "description?", "awsAccountId?", "awsAccountRegion?", "userParameters?" }` |
| **GET** | `/` | 查询列表 (`ListEnvironmentProfiles`) | **Params:** `?projectIdentifier=&environmentBlueprintIdentifier=&awsAccountId=&awsAccountRegion=&name=&maxResults=10&nextToken=` |
| **GET** | `/{identifier}` | 获取详情 (`GetEnvironmentProfile`) | **Resp (200):** EnvironmentProfile 详情 |
| **PUT** | `/{identifier}` | 更新 Profile (`UpdateEnvironmentProfile`) | **Body:** `{ "name?", "description?", "awsAccountId?", "awsAccountRegion?", "userParameters?" }` |
| **DELETE** | `/{identifier}` | 删除 Profile (`DeleteEnvironmentProfile`) | **Resp (204):** 若仍有 Environment 引用则返回 `409` |

### 4. Environment 接口
**Base Path:** `/v2/domains/{domainIdentifier}/environments`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Environment (`CreateEnvironment`) | **Body:** `{ "name", "projectIdentifier", "environmentProfileIdentifier?" (V1) / "environmentConfigurationId?" (V2), "description?", "glossaryTerms?", "userParameters?", ... }` |
| **GET** | `/` | 查询列表 (`ListEnvironments`) | **Params:** `?projectIdentifier=&environmentProfileIdentifier=&environmentBlueprintIdentifier=&awsAccountId=&awsAccountRegion=&provider=&status=&name=&maxResults=10&nextToken=` |
| **GET** | `/{identifier}` | 获取详情 (`GetEnvironment`) | **Resp (200):** Environment 详情 |
| **PATCH** | `/{identifier}` | 更新 Environment (`UpdateEnvironment`) | **Body:** `{ "name?", "description?", "glossaryTerms?", "userParameters?" }` |
| **DELETE** | `/{identifier}` | 删除 Environment (`DeleteEnvironment`) | **Resp (204):** 空响应体 |

### 5. Asset / Listing / Search 接口
**Base Path:** `/v2/domains/{domainIdentifier}`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/assets` | 创建资产 (`CreateAsset`) | **Body:** `{ "name", "owningProjectIdentifier", "typeIdentifier", "typeRevision?", "description?", "externalIdentifier?", "formsInput?", "glossaryTerms?" }`<br>**Resp (201):** 生成 `revision: "1"`（同时写入 `REV#1` 与 `LATEST`） |
| **GET** | `/assets/{identifier}` | 获取资产 (`GetAsset`) | **Params:** `?revision=1`（可选，不传返回最新版本 `LATEST`）<br>**Resp (200):** Asset 详情 |
| **POST** | `/assets/{identifier}/revisions` | 创建新版本 (`CreateAssetRevision`) | **Body:** `{ "name", "description?", "typeRevision?", "formsInput?", "glossaryTerms?" }`<br>**Resp (201):** 递增 `revision`（`1 -> 2 -> ...`），保留首次创建时间与 Listing 信息 |
| **DELETE** | `/assets/{identifier}` | 删除资产 (`DeleteAsset`) | **Resp (204):** 删除 `LATEST` 与所有历史 `REV#*`；若存在 `ACTIVE` Listing 返回 `409 ConflictException` |
| **POST** | `/listings/change-set` | 发布 / 下架 (`CreateListingChangeSet`) | **Body:** `{ "action": "PUBLISH|UNPUBLISH", "entityType": "ASSET", "entityIdentifier", "entityRevision?" }`<br>**Resp (200):** `{ "listingId", "listingRevision", "status": "ACTIVE|INACTIVE" }` |
| **POST** | `/search` | 搜索目录 (`Search`) | **Body:** `{ "searchScope": "ASSET", "owningProjectIdentifier?", "searchText?", "maxResults?", "nextToken?" }`<br>**Resp (200):** `{ "items": [{ "assetItem": { "identifier": "...", ... } }], "nextToken", "totalMatchCount" }` |

---

## 💻 开发指南

### 跨资源关系与删除依赖链
```text
Domain (AVAILABLE)
 └── Project (ACTIVE, 同 Domain 下名称唯一)
      ├── EnvironmentProfile (同 Domain 下名称唯一)
      ├── Environment (引用所属 Project 的 Profile，同 Project 下名称唯一)
      └── Asset (直接归属 owningProjectId，不可变 Revision，同 Domain 下 externalIdentifier 唯一)
           └── Listing (PUBLISH -> ACTIVE，删除 Asset 前须 UNPUBLISH)
```

* **删除防孤儿约束**：
  * `DeleteAsset`：若 `listing.listingStatus == ACTIVE`，返回 `409 ConflictException`，需先调用 `CreateListingChangeSet(UNPUBLISH)`；删除时清理所有历史 Revision。
  * `DeleteEnvironmentProfile`：若仍有 `Environment` 引用，返回 `409`。
  * `DeleteProject`：默认检查 `Environment` / `EnvironmentProfile` / `Asset`（`409`），传 `skipDeletionCheck=true` 可跳过。
  * `DeleteDomain`：默认检查 `Asset` / `Environment` / `EnvironmentProfile` / `Project`（`409`）；传 `cascadeDelete=true` 按 `Asset(含全部Revision) -> Environment -> EnvironmentProfile -> Project -> Domain` 顺序级联删除。
