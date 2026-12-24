package com.meepio.middleware.aegis.id.admin.observation;

/**
 * 生产观测快照服务。
 *
 * <p>核心职责只有两个：把完整报表的 Summary 转成不可变快照，并把快照
 * 追加到存储。它不判断健康、不触发告警，也不修改任何发号状态。</p>
 */
public final class ObservationSnapshotService {

    /** 快照存储。 */
    private final ObservationSnapshotStore store;

    public ObservationSnapshotService(ObservationSnapshotStore store) {
        if (store == null) {
            throw new IllegalArgumentException("snapshot store must not be null");
        }
        this.store = store;
    }

    /**
     * 记录一次报表快照。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>先生成 snapshotId，保证写库意图可追踪；</li>
     *   <li>从报表提取 Summary 指标和数据源可用性；</li>
     *   <li>追加写入快照存储；重复 ID 返回 false，不覆盖历史。</li>
     * </ol>
     */
    public boolean record(ObservationReport report) {
        ObservationSnapshot snapshot = ObservationSnapshot.fromReport(
                ObservationSnapshot.newSnapshotId(), report);
        return store.insert(snapshot);
    }

    /** 查询历史快照，供趋势服务和测试使用。 */
    public java.util.List<ObservationSnapshot> list(
            ObservationSnapshotQuery query) {
        return store.list(query);
    }
}
