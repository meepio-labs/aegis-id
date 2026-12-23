package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_strict_sequence} 表的映射对象。
 *
 * <p>该表只服务 STRICT_CONTIGUOUS 场景，不与通用号段表混用。
 * current_seq 表示“下一个待发编号”，不是已发排他边界；
 * max_seq 表示布局允许的最大序列值。</p>
 */
public class StrictSequenceEntity {
    /** 场景 ID，与 id_scene.scene_id 一一对应。 */
    private String sceneId;
    /** 下一个待发的槽内序列值；初始值来自场景 initial_local_seq。 */
    private long currentSeq;
    /** 该场景允许的最大序列值，来自 ID 布局容量，禁止回绕。 */
    private long maxSeq;
    /** 序列状态：ACTIVE / CLOSED。 */
    private String status;
    /** 创建时间。 */
    private Date createdAt;
    /** 最后更新时间。 */
    private Date updatedAt;

    public String getSceneId() { return sceneId; }
    public void setSceneId(String sceneId) { this.sceneId = sceneId; }
    public long getCurrentSeq() { return currentSeq; }
    public void setCurrentSeq(long currentSeq) { this.currentSeq = currentSeq; }
    public long getMaxSeq() { return maxSeq; }
    public void setMaxSeq(long maxSeq) { this.maxSeq = maxSeq; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Date getCreatedAt() { return createdAt; }
    public void setCreatedAt(Date createdAt) { this.createdAt = createdAt; }
    public Date getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Date updatedAt) { this.updatedAt = updatedAt; }
}
