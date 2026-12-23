package com.meepio.middleware.aegis.id.core.model;

/**
 * 已从 Redis 拆给 JVM 的本地号段。
 *
 * <p>{@code [start, end)} 是排他区间，start 和 end 均为槽内序列，
 * 最终 ID 还需要通过 {@code IdLayout.encode(slotId, seq)} 编码。
 * JVM 崩溃后未用完的尾部不能回收，应按永久跳号处理。</p>
 */
public final class Segment {
    private final String sceneId;
    private final int slotId;
    private final long epoch;
    private final String rangeId;
    private final String allocId;
    private final long start;
    private final long end;

    public Segment(String sceneId, int slotId, long epoch, String rangeId,
                   String allocId, long start, long end) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.epoch = epoch;
        this.rangeId = rangeId;
        this.allocId = allocId;
        this.start = start;
        this.end = end;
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

    public String getAllocId() {
        return allocId;
    }

    public long getStart() {
        return start;
    }

    public long getEnd() {
        return end;
    }

    public long size() {
        return end - start;
    }
}
