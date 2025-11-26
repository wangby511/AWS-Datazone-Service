package com.example.model;

/**
 * 集中管理所有 DataZone 核心资源的生命周期状态枚举。
 */
public class StatusEnums {

    /**
     * Domain 资源的生命周期状态。
     */
    public static enum DomainStatus {
        CREATING, // 默认创建状态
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
        ACTIVE, // 默认创建状态
        DELETING,
        DELETE_FAILED,
        UPDATING,
        UPDATE_FAILED,
        MOVING
    }
}
