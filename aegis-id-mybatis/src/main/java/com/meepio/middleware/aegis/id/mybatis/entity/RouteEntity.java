package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_route} 表的 MyBatis 映射对象。
 *
 * <p>路由版本只描述当前槽应访问的 Redis bucket，不能替代 epoch。
 * epoch 表示发号资格代次，routeVersion 表示路由发布版本；二者必须分开比较。</p>
 */
public class RouteEntity {
    /** 场景 ID。 */
    private String sceneId;
    /** 逻辑槽 ID。 */
    private int slotId;
    /** 路由发布版本，用于区分同一槽的新旧 Redis bucket / 路由配置。 */
    private long routeVersion;
    /** 路由发布时的槽代次；晚到旧路由写必须被 epoch/routeVersion 拒绝。 */
    private long epoch;
    /** Redis bucket 标识；迁移时新 bucket 与旧 bucket 的存量必须隔离。 */
    private String redisBucket;
    /** 路由状态；ACTIVE 表示当前允许按该路由补段。 */
    private String status;
    /** 路由发布时间，用于故障复盘和路由切换审计。 */
    private Date publishedAt;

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

    public long getRouteVersion() {
        return routeVersion;
    }

    public void setRouteVersion(long routeVersion) {
        this.routeVersion = routeVersion;
    }

    public long getEpoch() {
        return epoch;
    }

    public void setEpoch(long epoch) {
        this.epoch = epoch;
    }

    public String getRedisBucket() {
        return redisBucket;
    }

    public void setRedisBucket(String redisBucket) {
        this.redisBucket = redisBucket;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Date getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Date publishedAt) {
        this.publishedAt = publishedAt;
    }
}
