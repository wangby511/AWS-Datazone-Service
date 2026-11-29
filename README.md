# ☁️ AWS DataZone 模拟服务 (Java Backend)

[![Java](https://img.shields.io/badge/Java-17-orange)](https://www.oracle.com/java/)
[![Build](https://img.shields.io/badge/Build-Maven-blue)](https://maven.apache.org/)
[![AWS](https://img.shields.io/badge/AWS-Lambda%20%7C%20DynamoDB-yellow)](https://aws.amazon.com/)

这是一个基于 AWS Lambda 和 DynamoDB 构建的后端服务，对照 [Amazon DataZone API Reference](https://docs.aws.amazon.com/datazone/latest/APIReference/API_Operations.html) 模拟核心资源管理功能。当前提供 **Domain (领域)** 和 **Project (项目)** 的完整 CRUD、`/v2` RESTful 契约与跨资源关系校验。

## 📚 目录
- [架构设计](#-架构设计)
- [快速开始](#-快速开始)
- [API 文档](#-api-文档)
  - [Domain 接口](#1-domain-接口)
  - [Project 接口](#2-project-接口)
- [开发指南](#-开发指南)

## 🏗 架构设计

* **计算层**: AWS Lambda (Java 17) 接收 API Gateway 代理请求。
* **分发层**: `EnvironmentDispatcher` 根据 `/v2` Resource Path 和 HTTP Method 路由到对应 `RouteHandler`，并统一配置 Jackson (`NON_NULL`) 与 AWS 风格 JSON 错误响应 (`Content-Type: application/json`、`x-amzn-ErrorType`)。
* **存储层**: Amazon DynamoDB (AWS SDK v2 Enhanced Client，`@DynamoDbPartitionKey` / `@DynamoDbSecondaryPartitionKey` 声明在 getter 方法上)。
    * **Domain 表**: 主键 `id` (`dzd[-_][a-zA-Z0-9_-]{1,36}`)。
    * **Project 表**: 主键 `id` (`[a-zA-Z0-9_-]{1,36}`)，GSI `by-domain` (Partition Key: `domainId`)。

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

> 路径参数说明：由于 API Gateway 不允许在同一父路径 `/v2/domains` 下定义两个不同的动态路径参数，单个 Domain 接口与嵌套 Project 接口统一使用 `{domainIdentifier}`。

### 1. Domain 接口
**Base Path:** `/v2/domains`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Domain (`CreateDomain`) | **Body:** `{ "name", "description?", "domainExecutionRole", "serviceRole?", "kmsKeyIdentifier?", "clientToken?", "domainVersion?", "tags?" }`<br>**Resp (201):** `{ "id": "dzd-...", "arn": "...", "rootDomainUnitId": "...", "portalUrl": "...", "status": "AVAILABLE", ... }` |
| **GET** | `/` | 查询列表 (`ListDomains`) | **Params:** `?status=AVAILABLE&maxResults=10&nextToken=...` (`maxResults`: `1-50`)<br>**Resp (200):** `{ "items": [...], "nextToken": "..." }` |
| **GET** | `/{domainIdentifier}` | 获取详情 (`GetDomain`) | **Resp (200):** Domain 详情；不存在返回 `404 ResourceNotFoundException` |
| **PUT** | `/{domainIdentifier}` | 更新 Domain (`UpdateDomain`) | **Body:** `{ "name?", "description?", "domainExecutionRole?", "serviceRole?", "clientToken?" }`<br>**Resp (200):** 更新后的 Domain；`DELETING`/`DELETED` 状态返回 `409 ConflictException` |
| **DELETE** | `/{domainIdentifier}` | 删除 Domain (`DeleteDomain`) | **Params:** `?skipDeletionCheck=true` 或 `?cascadeDelete=true`（二者不可同时为 `true`）<br>**Resp (202):** `{ "status": "DELETING" }`；若仍有子 Project 且未跳过/级联则返回 `409 ConflictException` |

### 2. Project 接口
**Base Path:** `/v2/domains/{domainIdentifier}/projects`

| 方法 | URI | 描述 | 请求 / 响应说明 |
| :--- | :--- | :--- | :--- |
| **POST** | `/` | 创建 Project (`CreateProject`) | **Body:** `{ "name", "description?", "glossaryTerms?", "domainUnitId?", "projectProfileId?" }`<br>**Resp (201):** `{ "id": "...", "domainId": "dzd-...", "projectStatus": "ACTIVE", ... }` |
| **GET** | `/` | 查询列表 (`ListProjects`) | **Params:** `?name=...&maxResults=10&nextToken=...` (`maxResults`: `1-50`)<br>**Resp (200):** `{ "items": [...], "nextToken": "..." }` |
| **GET** | `/{identifier}` | 获取详情 (`GetProject`) | **Resp (200):** Project 详情；归属 Domain 不匹配返回 `404` |
| **PATCH** | `/{identifier}` | 更新 Project (`UpdateProject`) | **Body:** `{ "name?", "description?", "glossaryTerms?" }`<br>**Resp (200):** 更新后的 Project；同 Domain 下重名返回 `409 ConflictException` |
| **DELETE** | `/{identifier}` | 删除 Project (`DeleteProject`) | **Params:** `?skipDeletionCheck=true|false`<br>**Resp (202):** 空响应体 |

---

## 💻 开发指南

### 跨资源关系与校验规则
1. **Domain -> Project 强依赖**：
   * `CreateProject` / `UpdateProject` 要求父 Domain 存在 (`404`) 且处于 `AVAILABLE` 状态 (`409`)。
   * `ListProjects` 会先校验父 Domain 存在 (`404`)，再按 GSI `by-domain` (`domainId`) 查询。
   * 同一个 Domain 下 Project 名称唯一，重复创建或重命名返回 `409 ConflictException`。
   * `DeleteDomain` 默认检查该 Domain 下是否存在 Project，存在时返回 `409 ConflictException`；支持 `cascadeDelete=true` 级联删除子 Project，或 `skipDeletionCheck=true` 跳过检查。
2. **统一错误契约**：
   * 所有错误响应均为 JSON：`{ "code": "<ErrorType>", "message": "..." }`，并附带 `x-amzn-ErrorType` Header（`ValidationException` / `ResourceNotFoundException` / `ConflictException` / `InternalServerException`）。
3. **分页处理**：
   * `PaginationUtils` 将 DynamoDB `lastEvaluatedKey` 编码为 URL-safe Base64 `nextToken`（UTF-8），查询下一页时解码还原并校验关键属性（`id` / `domainId`）。
   * `maxResults` 范围 `1 ~ 50`（默认 `10`）。
