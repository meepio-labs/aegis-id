package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_alloc_observation} 表的 MyBatis 映射对象。
 *
 * <p>该表是 Redis 拆段的观测与对账数据，不是正确性权威。{@code allocId}
 * 用于超时后的幂等查询；若无法确认领取结果，相关号段应冻结或废弃，
 * 不能凭观测记录重新发放。</p>
 */
public class AllocObservationEntity {
    /** 小批领取意图 ID，由 JVM 在请求 Redis 前生成并持久化；超时后用它恢复同一批。 */
    private String allocId;
    /** 发号场景 ID；与 mode 一样属于场景契约的一部分。 */
    private String sceneId;
    /** 逻辑槽编号，最终会编码进 ID 的 slotId 位。 */
    private int slotId;
    /** 拆段发生时的槽代次，用于识别旧代 Redis/JVM 的晚到上报。 */
    private long epoch;
    /** 本次小批所属的 DB 大区间授权 ID。 */
    private String rangeId;
    /** 小批起始号，包含在区间内。 */
    private long start;
    /** 小排他边界，表示最多可发到 end - 1；必须落在 range 的 [start,end) 内。 */
    private long end;
    /** 领取该批的 JVM 消费者身份。 */
    private String consumer;
    /** 请求指纹，用于识别同一逻辑领取；不能与不同区间复用。 */
    private String requestFingerprint;
    /**
     * 观测状态。
     *
     * <p>该字段描述“看见过什么”，不是权威状态机；Redis 回退时不能依据它
     * 直接继续补段，必须进入冻结/恢复流程。</p>
     */
    private String observedStatus;
    /** 采集时间，用于对账窗口和观测数据的新鲜度判断。 */
    private Date collectedAt;

    public String getAllocId() {
        return allocId;
    }

    public void setAllocId(String allocId) {
        this.allocId = allocId;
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

    public String getRangeId() {
        return rangeId;
    }

    public void setRangeId(String rangeId) {
        this.rangeId = rangeId;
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

    public String getConsumer() {
        return consumer;
    }

    public void setConsumer(String consumer) {
        this.consumer = consumer;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public void setRequestFingerprint(String requestFingerprint) {
        this.requestFingerprint = requestFingerprint;
    }

    public String getObservedStatus() {
        return observedStatus;
    }

    public void setObservedStatus(String observedStatus) {
        this.observedStatus = observedStatus;
    }

    public Date getCollectedAt() {
        return collectedAt;
    }

    public void setCollectedAt(Date collectedAt) {
        this.collectedAt = collectedAt;
    }
}
