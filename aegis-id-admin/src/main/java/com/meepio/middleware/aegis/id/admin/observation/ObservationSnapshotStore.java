package com.meepio.middleware.aegis.id.admin.observation;

import java.util.List;

/**
 * 生产观测快照存储 SPI。
 *
 * <p>快照用于趋势分析和容量规划，不是发号正确性依据。存储实现只需要
 * 保证插入完整、按时间范围查询和稳定排序；即使丢失部分快照，也不允许
 * 把空趋势解释为“无风险”。</p>
 */
public interface ObservationSnapshotStore {

    /**
     * 插入快照。
     *
     * <p>snapshotId 由调用方生成并持久化意图。若使用支持唯一键的持久化
     * 实现，重复 snapshotId 应返回 false，供调用方审计而不是覆盖历史。</p>
     */
    boolean insert(ObservationSnapshot snapshot);

    /**
     * 按时间窗口查询，按 capturedAtMillis 升序返回。
     */
    List<ObservationSnapshot> list(ObservationSnapshotQuery query);
}
