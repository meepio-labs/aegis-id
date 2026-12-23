package com.meepio.middleware.aegis.id.core.model;

/**
 * Redis 槽级安装状态的只读快照。
 *
 * <p>该对象仅用于对账、观测和故障判断，不是权威状态。 authoritative
 * epoch / routeVersion / authorizedEnd 仍以 DB 的 {@code id_slot_state}
 * 和 {@code id_range_grant} 为准。</p>
 */
public final class SegmentState {
    /** 场景 ID；必须与请求的 sceneId 完全一致。 */
    private final String sceneId;
    /** 逻辑槽 ID；必须与请求的 slotId 完全一致。 */
    private final int slotId;
    /** Redis 当前安装的 epoch；小于 DB epoch 时怀疑主从回退。 */
    private final long epoch;
    /** Redis 当前安装的路由版本；小于 DB routeVersion 时怀疑旧路由。 */
    private final long routeVersion;
    /** Redis 当前安装的大区间授权 ID。 */
    private final String rangeId;
    /** 已安装授权的起始序列，包含在区间内。 */
    private final long start;
    /** 已安装授权的排他末端；Redis cursor 不能越过该红线。 */
    private final long end;
    /** Redis 已拆给 JVM 的排他位置；观测值，不用于回收号码。 */
    private final long cursor;

    public SegmentState(String sceneId, int slotId, long epoch, long routeVersion,
                        String rangeId, long start, long end, long cursor) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.epoch = epoch;
        this.routeVersion = routeVersion;
        this.rangeId = rangeId;
        this.start = start;
        this.end = end;
        this.cursor = cursor;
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

    public long getRouteVersion() {
        return routeVersion;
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

    public long getCursor() {
        return cursor;
    }
}
