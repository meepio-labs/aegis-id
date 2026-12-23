package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_range_grant} 表的 MyBatis 映射对象。
 *
 * <p>区间使用排他上界：{@code start} 可用，{@code end} 不可用。
 * {@code rangeId} 是授权幂等键，重试必须复用同一个值；数据库唯一约束
 * 与槽前沿条件更新共同防止同一段被授权两次。</p>
 */
public class RangeGrantEntity {
    /** DB 大区间授权 ID，由发起方先生成并持久化，同一逻辑授权重试必须复用。 */
    private String rangeId;
    /** 场景 ID。 */
    private String sceneId;
    /** 逻辑槽 ID；range 只能在该槽的 sequence 空间内。 */
    private int slotId;
    /** 授权时的槽代次；旧 epoch 的授权不能安装到新代次。 */
    private long epoch;
    /** 授权起始号，包含在区间内。 */
    private long start;
    /** 授权排他边界；[start,end) 一经授权即视为预占，尾部不回收。 */
    private long end;
    /** 申请该区间的发号服务/实例身份，用于 owner fencing。 */
    private String owner;
    /** 授权状态：REQUESTED/GRANTED/INSTALLED/CONSUMING/CLOSED/ABANDONED 等。 */
    private String status;
    /** 同一逻辑授权的请求指纹，rangeId 重试时必须一致。 */
    private String requestFingerprint;
    /** 授权创建时间。 */
    private Date createdAt;
    /** 状态和审计信息最后更新时间。 */
    private Date updatedAt;

    public String getRangeId() {
        return rangeId;
    }

    public void setRangeId(String rangeId) {
        this.rangeId = rangeId;
    }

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

    public long getStart() {
        return start;
    }

    public void setStart(long start) {
        this.start = start;
    }

    public long getEnd() {
        return end;
    }

    public void setEnd(long end) {
        this.end = end;
    }

    public String getOwner() {
        return owner;
    }

    public void setOwner(String owner) {
        this.owner = owner;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public void setRequestFingerprint(String requestFingerprint) {
        this.requestFingerprint = requestFingerprint;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }

    public Date getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }
}
