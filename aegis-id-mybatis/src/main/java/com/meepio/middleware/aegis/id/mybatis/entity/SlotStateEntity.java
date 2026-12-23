package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_slot_state} 表的 MyBatis 映射对象。
 *
 * <p>{@code authorizedEnd} 是 DB 权威前沿：一旦授权成功，即使号段后续没有
 * 被 Redis 或 JVM 使用，也不允许回退。{@code version} 是乐观锁版本，
 * 条件更新必须检查它，防止并发授权覆盖彼此。</p>
 */
public class SlotStateEntity {
    /** 场景 ID。 */
    private String sceneId;
    /** 逻辑槽编号，范围由场景 ID 规则决定。 */
    private int slotId;
    /**
     * 当前发号权威代次。
     *
     * <p>DB 是 epoch 的唯一权威。Redis/JVM 中的 epoch 只是缓存；发生回退、
     * 迁移或故障切换时必须以 DB 条件更新后的 epoch 为准。</p>
     */
    private long epoch;
    /** 路由版本，用于区分同一 epoch 下不同的 Redis bucket / 路由发布。 */
    private long routeVersion;
    /**
     * 槽内已授权排他边界。
     *
     * <p>表示 [0,authorizedEnd) 都不可再发放；即使授权未消费完，尾部也不回收。
     * 新授权必须从该边界开始，并使用条件更新推进。</p>
     */
    private long authorizedEnd;
    /** 运行状态：NORMAL / DB_ONLY / FROZEN 等，决定槽是否允许继续授权和拆段。 */
    private String runtimeState;
    /** 当前槽 owner，用于 owner fencing 与故障恢复审计。 */
    private String owner;
    /** 乐观锁版本；条件更新失败时当前事务必须回滚。 */
    private long version;
    /** 槽权威状态最后更新时间。 */
    private Date updatedAt;

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public void setSlotId(int slotId) {
        this.slotId = slotId;
    }

    public long getEpoch() {
        return epoch;
    }

    public void setEpoch(long epoch) {
        this.epoch = epoch;
    }

    public long getRouteVersion() {
        return routeVersion;
    }

    public void setRouteVersion(long routeVersion) {
        this.routeVersion = routeVersion;
    }

    public long getAuthorizedEnd() {
        return authorizedEnd;
    }

    public void setAuthorizedEnd(long authorizedEnd) {
        this.authorizedEnd = authorizedEnd;
    }

    public String getRuntimeState() {
        return runtimeState;
    }

    public void setRuntimeState(String runtimeState) {
        this.runtimeState = runtimeState;
    }

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public long getVersion() {
        return version;
    }

    public void setVersion(long version) {
        this.version = version;
    }

    public Date getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }
}
