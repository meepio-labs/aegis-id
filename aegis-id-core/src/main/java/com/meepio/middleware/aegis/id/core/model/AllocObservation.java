package com.meepio.middleware.aegis.id.core.model;

/**
 * Redis 拆给 JVM 的小批观测记录。
 *
 * <p>这不是授权记录，也不代表 JVM 已实际返回全部 ID。它用于对账：
 * DB 可以审计 Redis 曾经给哪个 consumer 拆出哪个
 * {@code [start, end)}，以及该 {@code allocId} 的恢复状态。</p>
 *
 * <p>同一个 {@code allocId} 只能对应一个区间。重试时必须命中原记录；
 * 若出现区间冲突，说明幂等协议被破坏，应停止发号并进入故障流程。</p>
 */
public final class AllocObservation {
    private final String allocId;
    private final String sceneId;
    private final int slotId;
    private final long epoch;
    private final String rangeId;
    private final long start;
    private final long end;
    private final String consumer;
    private final String requestFingerprint;
    private final AllocStatus status;

    /**
     * 创建默认 OBSERVED 记录。
     *
     * <p>指纹默认由 {@code allocId + ":" + consumer} 组成，仅适合测试。
     * 生产调用方应显式传入可识别同一逻辑请求的完整指纹。</p>
     */
    public AllocObservation(String allocId, String sceneId, int slotId, long epoch,
                            String rangeId, long start, long end, String consumer) {
        this(allocId, sceneId, slotId, epoch, rangeId, start, end, consumer,
                allocId + ":" + consumer, AllocStatus.OBSERVED);
    }

    public AllocObservation(String allocId, String sceneId, int slotId, long epoch,
                            String rangeId, long start, long end, String consumer,
                            String requestFingerprint, AllocStatus status) {
        this.allocId = allocId;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.epoch = epoch;
        this.rangeId = rangeId;
        this.start = start;
        this.end = end;
        this.consumer = consumer;
        this.requestFingerprint = requestFingerprint;
        this.status = status;
    }

    public String getAllocId() {
        return allocId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public long getEpoch() {
        return epoch;
    }

    public String getRangeId() {
        return rangeId;
    }

    public long getStart() {
        return start;
    }

    public long getEnd() {
        return end;
    }

    public String getConsumer() {
        return consumer;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public AllocStatus getStatus() {
        return status;
    }
}
