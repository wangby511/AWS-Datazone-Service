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
}
