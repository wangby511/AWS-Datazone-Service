package com.example.model;

/**
 * 集中管理所有 DataZone 核心资源的生命周期状态与操作枚举。
 */
public class StatusEnums {

    /**
     * Domain 资源的生命周期状态。
     */
    public static enum DomainStatus {
        CREATING,
        AVAILABLE,
        CREATION_FAILED,
        DELETING,
        DELETED,
        DELETION_FAILED
    }

    /**
     * Project 资源的生命周期状态。
     */
    public static enum ProjectStatus {
        ACTIVE,
        DELETING,
        DELETE_FAILED,
        UPDATING,
        UPDATE_FAILED,
        MOVING
    }

    /**
     * Environment 资源的生命周期状态（对齐 AWS DataZone EnvironmentStatus）。
     */
    public static enum EnvironmentStatus {
        ACTIVE,
        CREATING,
        UPDATING,
        DELETING,
        CREATE_FAILED,
        UPDATE_FAILED,
        DELETE_FAILED,
        VALIDATION_FAILED,
        SUSPENDED,
        DISABLED,
        EXPIRED,
        DELETED,
        INACCESSIBLE
    }

    /**
     * Listing 发布状态（对齐 AWS DataZone ListingStatus）。
     */
    public static enum ListingStatus {
        CREATING,
        ACTIVE,
        INACTIVE
    }

    /**
     * CreateListingChangeSet 的操作类型。
     */
    public static enum ChangeAction {
        PUBLISH,
        UNPUBLISH
    }

    /**
     * CreateListingChangeSet 的实体类型。
     */
    public static enum ChangeEntityType {
        ASSET,
        DATA_PRODUCT
    }

    /**
     * Search API 的搜索范围（对齐 AWS DataZone InventorySearchScope）。
     */
    public static enum InventorySearchScope {
        ASSET,
        GLOSSARY,
        GLOSSARY_TERM,
        DATA_PRODUCT
    }

    /**
     * DataSource 资源的生命周期状态（对齐 AWS DataZone DataSourceStatus）。
     */
    public static enum DataSourceStatus {
        CREATING,
        FAILED_CREATION,
        READY,
        UPDATING,
        FAILED_UPDATE,
        RUNNING,
        DELETING,
        FAILED_DELETION
    }

    /**
     * DataSource 启用状态（对齐 AWS DataZone EnableSetting）。
     */
    public static enum EnableSetting {
        ENABLED,
        DISABLED
    }

    /**
     * DataSourceRun 执行状态（对齐 AWS DataZone DataSourceRunStatus）。
     */
    public static enum DataSourceRunStatus {
        REQUESTED,
        RUNNING,
        SUCCESS,
        PARTIALLY_SUCCEEDED,
        FAILED
    }

    /**
     * DataSourceRun 触发类型（对齐 AWS DataZone DataSourceRunType）。
     */
    public static enum DataSourceRunType {
        PRIORITIZED,
        SCHEDULED
    }

    /**
     * SubscriptionRequest 审批状态（对齐 AWS DataZone SubscriptionRequestStatus）。
     */
    public static enum SubscriptionRequestStatus {
        PENDING,
        ACCEPTED,
        REJECTED
    }

    /**
     * Subscription 生效状态（对齐 AWS DataZone SubscriptionStatus）。
     */
    public static enum SubscriptionStatus {
        APPROVED,
        REVOKED,
        CANCELLED
    }

    /**
     * SubscriptionTarget 授权创建模式。
     */
    public static enum SubscriptionGrantCreationMode {
        AUTOMATIC,
        MANUAL
    }

    /**
     * SubscriptionGrant 中单个资产的授权状态（对齐 AWS DataZone SubscriptionGrantStatus）。
     */
    public static enum SubscriptionGrantStatus {
        GRANT_PENDING,
        REVOKE_PENDING,
        GRANT_IN_PROGRESS,
        REVOKE_IN_PROGRESS,
        GRANTED,
        REVOKED,
        GRANT_FAILED,
        REVOKE_FAILED
    }

    /**
     * SubscriptionGrant 聚合状态（对齐 AWS DataZone SubscriptionGrantOverallStatus）。
     */
    public static enum SubscriptionGrantOverallStatus {
        PENDING,
        IN_PROGRESS,
        COMPLETED,
        GRANT_FAILED,
        REVOKE_FAILED,
        GRANT_AND_REVOKE_FAILED,
        INACCESSIBLE
    }

    /**
     * UserProfile 创建/搜索时的用户类型（对齐 AWS DataZone UserType）。
     */
    public static enum UserType {
        IAM_USER,
        IAM_ROLE,
        SSO_USER,
        IAM_ROLE_SESSION
    }

    /**
     * UserProfile 实体类型（对齐 AWS DataZone UserProfileType）。
     */
    public static enum UserProfileType {
        IAM,
        SSO
    }

    /**
     * UserProfile 状态（对齐 AWS DataZone UserProfileStatus）。
     */
    public static enum UserProfileStatus {
        ASSIGNED,
        NOT_ASSIGNED,
        ACTIVATED,
        DEACTIVATED
    }

    /**
     * ProjectMembership 角色指派（对齐 AWS DataZone UserDesignation）。
     */
    public static enum UserDesignation {
        PROJECT_OWNER,
        PROJECT_CONTRIBUTOR,
        PROJECT_CATALOG_VIEWER,
        PROJECT_CATALOG_CONSUMER,
        PROJECT_CATALOG_STEWARD
    }

    /**
     * EntityOwner 支持的实体类型（对齐 AWS DataZone DataZoneEntityType）。
     */
    public static enum DataZoneEntityType {
        DOMAIN_UNIT
    }

    /**
     * FormType 状态（对齐 AWS DataZone FormTypeStatus）。
     */
    public static enum FormTypeStatus {
        ENABLED,
        DISABLED
    }

    /**
     * Glossary 状态（对齐 AWS DataZone GlossaryStatus）。
     */
    public static enum GlossaryStatus {
        ENABLED,
        DISABLED
    }

    /**
     * GlossaryTerm 状态（对齐 AWS DataZone GlossaryTermStatus）。
     */
    public static enum GlossaryTermStatus {
        ENABLED,
        DISABLED
    }

    /**
     * Glossary / GlossaryTerm 使用限制（对齐 AWS DataZone GlossaryUsageRestriction）。
     */
    public static enum GlossaryUsageRestriction {
        ASSET_GOVERNED_TERMS
    }

    /**
     * SearchTypes 查询范围（对齐 AWS DataZone TypesSearchScope）。
     */
    public static enum TypesSearchScope {
        ASSET_TYPE,
        FORM_TYPE,
        LINEAGE_NODE_TYPE
    }

    /**
     * DataProduct 生命周期状态（对齐 AWS DataZone DataProductStatus）。
     */
    public static enum DataProductStatus {
        CREATED,
        CREATING,
        CREATE_FAILED
    }

    /**
     * DataProduct 打包成员类型（对齐 AWS DataZone DataProductItemType）。
     */
    public static enum DataProductItemType {
        ASSET
    }

    /**
     * AssetFilter 校验状态（对齐 AWS DataZone FilterStatus）。
     */
    public static enum FilterStatus {
        VALID,
        INVALID
    }

    /**
     * Notification category (aligned with AWS DataZone NotificationType).
     */
    public static enum NotificationType {
        TASK,
        EVENT
    }

    /**
     * Notification recipient role (aligned with AWS DataZone NotificationRole).
     */
    public static enum NotificationRole {
        PROJECT_OWNER,
        PROJECT_CONTRIBUTOR,
        PROJECT_VIEWER,
        DOMAIN_OWNER,
        PROJECT_SUBSCRIBER
    }

    /**
     * Notification resource type (aligned with AWS DataZone NotificationResourceType).
     */
    public static enum NotificationResourceType {
        PROJECT
    }

    /**
     * Actionable notification task status (aligned with AWS DataZone TaskStatus).
     */
    public static enum TaskStatus {
        ACTIVE,
        INACTIVE
    }

    /**
     * Internal SQS control-plane task types processed by AsyncControlPlaneWorker.
     */
    public static enum AsyncTaskType {
        PROVISION_ENVIRONMENT,
        EXECUTE_DATA_SOURCE_RUN,
        PROVISION_SUBSCRIPTION_GRANT
    }
}
