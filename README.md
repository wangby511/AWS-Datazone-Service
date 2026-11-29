# ☁️ AWS DataZone 模拟服务 (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB-yellow)](https://aws.amazon.com/)

这是一个基于 AWS Lambda 和 DynamoDB 构建的后端服务，对照 [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html) 模拟核心资源管理功能。当前提供 **Domain**、**Project**、**EnvironmentProfile** 和 **Environment** 的完整 `/v2` RESTful CRUD 与跨资源关系校验。

## 📚 目录
- [架构设计](#-架构设计)
- [快速开始](#-快速开始)
- [API 文档](#-api-文档)
  - [1. Domain 接口](#1-domain-接口)
  - [2. Project 接口](#2-project-接口)
  - [3. EnvironmentProfile 接口](#3-environmentprofile-接口)
  - [4. Environment 接口](#4-environment-接口)
- [开发指南](#-开发指南)

## 🏗 架构设计

* **计算层**: AWS Lambda (Java 17) 接收 API Gateway 代理请求。
* **分发层**: `EnvironmentDispatcher` 根据 `/v2` Resource Path 和 HTTP Method 路由到对应 `RouteHandler`，并统一配置 Jackson (`NON_NULL`) 与 AWS 风格 JSON 错误响应 (`Content-Type: application/json`、`x-amzn-ErrorType`)。
* **存储层**: Amazon DynamoDB (AWS SDK v2 Enhanced Client，`@DynamoDbPartitionKey` / `@DynamoDbSecondaryPartitionKey` 声明在 getter 方法上)。
    * **Domain 表** (`DOMAIN_TABLE_NAME`): 主键 `id` (`dzd[-_][a-zA-Z0-9_-]{1,36}`)。
    * **Project 表** (`PROJ_TABLE_NAME`): 主键 `id`，GSI `by-domain` (`domainId`)。
    * **EnvironmentProfile 表** (`ENV_PROFILE_TABLE_NAME`): 主键 `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)。
    * **Environment 表** (`ENV_TABLE_NAME`): 主键 `id`，GSIs `by-domain` (`domainId`)、`by-project` (`projectId`)、`by-profile` (`environmentProfileId`)。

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
| **GET** | `/` | 查询列表 (`ListDomains`) | **Params:** `?status=AVAILABLE&maxResults=10&nextToken=...` (`maxResults`: `1-50`)<br>**Resp (200):** `{ "items": [...], "nextToken": "..." }` |
| **GET** | `/{domainIdentifier}` | 获取详情 (`GetDomain`) | **Resp (200):** Domain 详情；不存在返回 `404 ResourceNotFoundException` |
| **PUT** | `/{domainIdentifier}` | 更新 Domain (`UpdateDomain`) | **Body:** `{ "name?", "description?", "domainExecutionRole?", "serviceRole?", "clientToken?" }`<br>**Resp (200):** 更新后的 Domain；`DELETING`/`DELETED` 状态返回 `409 ConflictException` |
| **DELETE** | `/{domainIdentifier}` | 删除 Domain (`DeleteDomain`) | **Params:** `?skipDeletionCheck=true` 或 `?cascadeDelete=true`（二者不可同时为 `true`）<br>**Resp (202):** `{ "status": "DELETING" }`；若仍有子 Environment/EnvironmentProfile/Project 且未跳过/级联则返回 `409 ConflictException` |

### 2. Project 接口
**Base Path:** `/v2/domains/{domainIdentifier}/projects`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Project (`CreateProject`) | **Body:** `{ "name", "description?", "glossaryTerms?", "domainUnitId?", "projectProfileId?" }`<br>**Resp (201):** `{ "id": "...", "domainId": "dzd-...", "projectStatus": "ACTIVE", ... }` |
| **GET** | `/` | 查询列表 (`ListProjects`) | **Params:** `?name=...&maxResults=10&nextToken=...` (`maxResults`: `1-50`) |
| **GET** | `/{identifier}` | 获取详情 (`GetProject`) | **Resp (200):** Project 详情；归属 Domain 不匹配返回 `404` |
| **PATCH** | `/{identifier}` | 更新 Project (`UpdateProject`) | **Body:** `{ "name?", "description?", "glossaryTerms?" }`<br>**Resp (200):** 更新后的 Project；同 Domain 重名返回 `409` |
| **DELETE** | `/{identifier}` | 删除 Project (`DeleteProject`) | **Params:** `?skipDeletionCheck=true|false`<br>**Resp (202):** 空响应体；默认存在关联 Environment 或 EnvironmentProfile 时返回 `409 ConflictException` |

### 3. EnvironmentProfile 接口
**Base Path:** `/v2/domains/{domainIdentifier}/environment-profiles`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Profile (`CreateEnvironmentProfile`) | **Body:** `{ "name", "projectIdentifier", "environmentBlueprintIdentifier", "description?", "awsAccountId?", "awsAccountRegion?", "userParameters?" }`<br>**Resp (201):** `{ "id": "...", "domainId": "...", "projectId": "...", "environmentBlueprintId": "...", ... }` |
| **GET** | `/` | 查询列表 (`ListEnvironmentProfiles`) | **Params:** `?projectIdentifier=&environmentBlueprintIdentifier=&awsAccountId=&awsAccountRegion=&name=&maxResults=10&nextToken=` |
| **GET** | `/{identifier}` | 获取详情 (`GetEnvironmentProfile`) | **Resp (200):** EnvironmentProfile 详情 |
| **PUT** | `/{identifier}` | 更新 Profile (`UpdateEnvironmentProfile`) | **Body:** `{ "name?", "description?", "awsAccountId?", "awsAccountRegion?", "userParameters?" }`<br>**Resp (200):** 更新后的 Profile |
| **DELETE** | `/{identifier}` | 删除 Profile (`DeleteEnvironmentProfile`) | **Resp (204):** 空响应体；若仍有 Environment 引用该 Profile 返回 `409 ConflictException` |

### 4. Environment 接口
**Base Path:** `/v2/domains/{domainIdentifier}/environments`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Environment (`CreateEnvironment`) | **Body:** `{ "name", "projectIdentifier", "environmentProfileIdentifier", "description?", "glossaryTerms?", "userParameters?", "environmentAccountIdentifier?", "environmentAccountRegion?", "environmentBlueprintIdentifier?" }`<br>**Resp (201):** 自动继承 Profile 的账号/区域/蓝图，`status: "ACTIVE"` |
| **GET** | `/` | 查询列表 (`ListEnvironments`) | **Params:** `?projectIdentifier=&environmentProfileIdentifier=&environmentBlueprintIdentifier=&awsAccountId=&awsAccountRegion=&provider=&status=&name=&maxResults=10&nextToken=` |
| **GET** | `/{identifier}` | 获取详情 (`GetEnvironment`) | **Resp (200):** Environment 详情 |
| **PATCH** | `/{identifier}` | 更新 Environment (`UpdateEnvironment`) | **Body:** `{ "name?", "description?", "glossaryTerms?", "userParameters?" }`<br>**Resp (200):** 更新后的 Environment |
| **DELETE** | `/{identifier}` | 删除 Environment (`DeleteEnvironment`) | **Resp (204):** 空响应体 |

---

## 💻 开发指南

### 跨资源关系与删除依赖链
```text
Domain (AVAILABLE)
 └── Project (ACTIVE, 同 Domain 下名称唯一)
      ├── EnvironmentProfile (同 Domain 下名称唯一，关联 Blueprint)
      └── Environment (引用所属 Project 的 Profile，继承账号/区域/蓝图，同 Project 下名称唯一)
```

* **创建前置校验**：子资源创建时逐级校验父资源存在性（`404`）与可用状态（`409`）。
* **删除防孤儿约束**：
  * `DeleteEnvironmentProfile`：若仍有 `Environment` 引用，返回 `409 ConflictException`。
  * `DeleteProject`：默认检查是否仍有 `Environment` 或 `EnvironmentProfile`（`409`），传 `skipDeletionCheck=true` 可跳过。
  * `DeleteDomain`：默认检查是否仍有 `Environment` / `EnvironmentProfile` / `Project`（`409`）；传 `cascadeDelete=true` 按 `Environment -> EnvironmentProfile -> Project -> Domain` 顺序级联删除。
* **统一错误契约**：所有错误响应均为 JSON `{ "code": "<ErrorType>", "message": "..." }`，并携带 `x-amzn-ErrorType` Header。
