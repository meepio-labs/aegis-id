package com.meepio.middleware.aegis.id.core.model;

/**
 * DB 授权给 Redis 的大区间记录。
 *
 * <p>授权区间是权威预占：一旦 GRANTED，即使后续没有消费，也不能回收再发。
 * {@code rangeId} 是这次授权的幂等键，超时后只能用它查询原结果，
 * 禁止换一个新 ID 重新申请。</p>
 *
 * <p>{@code start} 与 {@code end} 表示槽内序列的排他区间，尚未编码 slotId。</p>
 */
public final class RangeGrant {
    private final String rangeId;
    private final String sceneId;
    private final int slotId;
    private final long epoch;
    private final long start;
    private final long end;
    private final String owner;
    private final String requestFingerprint;
    private final RangeGrantStatus status;

    public RangeGrant(String rangeId, String sceneId, int slotId, long epoch,
                      long start, long end, String owner, String requestFingerprint) {
        this(rangeId, sceneId, slotId, epoch, start, end, owner,
                requestFingerprint, RangeGrantStatus.GRANTED);
    }

    public RangeGrant(String rangeId, String sceneId, int slotId, long epoch,
                      long start, long end, String owner, String requestFingerprint,
                      RangeGrantStatus status) {
        this.rangeId = rangeId;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.epoch = epoch;
        this.start = start;
        this.end = end;
        this.owner = owner;
        this.requestFingerprint = requestFingerprint;
        this.status = status;
    }

    public String getRangeId() {
        return rangeId;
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

    public long getStart() {
        return start;
    }

    public long getEnd() {
        return end;
    }

    public String getOwner() {
        return owner;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public RangeGrantStatus getStatus() {
        return status;
    }
}
