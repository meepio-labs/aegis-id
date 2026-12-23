package com.meepio.middleware.aegis.id.core.model;

/**
 * 严格连号独立序列的只读状态。
 *
 * <p>currentSeq 是“下一个待发编号”，不是排他边界；maxSeq 是布局容量。
 * 该对象只用于管理后台可见性，不能作为号码回收或状态修复依据。</p>
 */
public final class StrictSequenceState {
    /** 场景 ID，与 id_scene 一一对应。 */
    private final String sceneId;
    /** 下一个待发的槽内序列值；事务回滚会一并回退该值。 */
    private final long currentSeq;
    /** 允许的最大序列值；达到后必须停止发号，禁止回绕。 */
    private final long maxSeq;
    /** 独立序列行状态：ACTIVE / CLOSED。 */
    private final StrictSequenceStatus status;

    public StrictSequenceState(String sceneId, long currentSeq,
                               long maxSeq, StrictSequenceStatus status) {
        this.sceneId = sceneId;
        this.currentSeq = currentSeq;
        this.maxSeq = maxSeq;
        this.status = status;
    }

    public String getSceneId() {
        return sceneId;
    }

    public long getCurrentSeq() {
        return currentSeq;
    }

    public long getMaxSeq() {
        return maxSeq;
    }

    public StrictSequenceStatus getStatus() {
        return status;
    }
}
