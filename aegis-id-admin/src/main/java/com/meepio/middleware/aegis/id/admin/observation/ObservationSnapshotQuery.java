package com.meepio.middleware.aegis.id.admin.observation;

/**
 * 观测快照查询条件。
 *
 * <p>时间窗口为左闭右开：fromMillis <= capturedAtMillis < toMillis。
 * 这样相邻小时 / 天的窗口不会重复包含边界快照。</p>
 */
public final class ObservationSnapshotQuery {

    /** 可选场景过滤；null 表示全部场景和全量快照。 */
    private final String sceneId;

    /** 窗口起点，毫秒时间戳。 */
    private final long fromMillis;

    /** 窗口终点，毫秒时间戳，必须大于起点。 */
    private final long toMillis;

    /** 返回快照数上限，防止一次趋势请求读取过多历史。 */
    private final int limit;

    public ObservationSnapshotQuery(String sceneId,
                                    long fromMillis,
                                    long toMillis,
                                    int limit) {
        if (toMillis <= fromMillis) {
            throw new IllegalArgumentException(
                    "snapshot query toMillis must be greater than fromMillis");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("snapshot query limit must be positive");
        }
        this.sceneId = sceneId;
        this.fromMillis = fromMillis;
        this.toMillis = toMillis;
        this.limit = limit;
    }

    public String getSceneId() {
        return sceneId;
    }

    public long getFromMillis() {
        return fromMillis;
    }

    public long getToMillis() {
        return toMillis;
    }

    public int getLimit() {
        return limit;
    }
}
