package com.meepio.middleware.aegis.id.admin.observation;

import java.util.Collections;
import java.util.List;

/**
 * 生产观测趋势报表。
 *
 * <p>趋势只基于已持久化的快照，不实时拉取历史明细。这样控制台刷新成本
 * 稳定，也保留了“当时看到的指标”而非“用当前数据重算过去”的审计口径。</p>
 */
public final class ObservationTrendReport {

    /** 查询场景；null 表示平台全量。 */
    private final String sceneId;

    /** 查询窗口起点，毫秒时间戳。 */
    private final long fromMillis;

    /** 查询窗口终点，毫秒时间戳。 */
    private final long toMillis;

    /** 聚合桶宽度，单位毫秒。 */
    private final long bucketMillis;

    /** 参与聚合的快照数量。 */
    private final int snapshotCount;

    /**
     * 数据源是否完整。
     *
     * <p>只要任一快照缺少对账、故障切换或恢复历史，整个趋势的对应结论
     * 都必须降级为不完整，不能把缺数据窗口解释为指标归零。</p>
     */
    private final boolean dataComplete;

    /** 按时间桶聚合后的趋势点，按 bucketStartMillis 升序。 */
    private final List<TrendPoint> points;

    public ObservationTrendReport(String sceneId,
                                  long fromMillis,
                                  long toMillis,
                                  long bucketMillis,
                                  int snapshotCount,
                                  boolean dataComplete,
                                  List<TrendPoint> points) {
        this.sceneId = sceneId;
        this.fromMillis = fromMillis;
        this.toMillis = toMillis;
        this.bucketMillis = bucketMillis;
        this.snapshotCount = snapshotCount;
        this.dataComplete = dataComplete;
        this.points = Collections.unmodifiableList(points);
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

    public long getBucketMillis() {
        return bucketMillis;
    }

    public int getSnapshotCount() {
        return snapshotCount;
    }

    public boolean isDataComplete() {
        return dataComplete;
    }

    public List<TrendPoint> getPoints() {
        return points;
    }

    /**
     * 单个时间桶的趋势值。
     *
     * <p>latest 表示桶内最后一条快照，用于观察当前水平；max 表示桶内
     * 峰值，用于发现瞬时风险；两者配合能避免峰值被后续恢复掩盖。</p>
     */
    public static final class TrendPoint {
        private final long bucketStartMillis;
        private final int snapshotCount;
        private final ObservationSnapshot latest;
        private final int maxConfirmedDuplicateCount;
        private final int maxDuplicateRiskCount;
        private final long maxEstimatedSkippedIdCount;
        private final int maxStalledSlotCount;
        private final long maxRecoveryLatencyMillis;
        private final int maxCapacityWarningCount;
        private final int maxCapacityCriticalCount;

        public TrendPoint(long bucketStartMillis,
                          int snapshotCount,
                          ObservationSnapshot latest,
                          int maxConfirmedDuplicateCount,
                          int maxDuplicateRiskCount,
                          long maxEstimatedSkippedIdCount,
                          int maxStalledSlotCount,
                          long maxRecoveryLatencyMillis,
                          int maxCapacityWarningCount,
                          int maxCapacityCriticalCount) {
            this.bucketStartMillis = bucketStartMillis;
            this.snapshotCount = snapshotCount;
            this.latest = latest;
            this.maxConfirmedDuplicateCount = maxConfirmedDuplicateCount;
            this.maxDuplicateRiskCount = maxDuplicateRiskCount;
            this.maxEstimatedSkippedIdCount = maxEstimatedSkippedIdCount;
            this.maxStalledSlotCount = maxStalledSlotCount;
            this.maxRecoveryLatencyMillis = maxRecoveryLatencyMillis;
            this.maxCapacityWarningCount = maxCapacityWarningCount;
            this.maxCapacityCriticalCount = maxCapacityCriticalCount;
        }

        public long getBucketStartMillis() {
            return bucketStartMillis;
        }

        public int getSnapshotCount() {
            return snapshotCount;
        }

        public ObservationSnapshot getLatest() {
            return latest;
        }

        public int getMaxConfirmedDuplicateCount() {
            return maxConfirmedDuplicateCount;
        }

        public int getMaxDuplicateRiskCount() {
            return maxDuplicateRiskCount;
        }

        public long getMaxEstimatedSkippedIdCount() {
            return maxEstimatedSkippedIdCount;
        }

        public int getMaxStalledSlotCount() {
            return maxStalledSlotCount;
        }

        public long getMaxRecoveryLatencyMillis() {
            return maxRecoveryLatencyMillis;
        }

        public int getMaxCapacityWarningCount() {
            return maxCapacityWarningCount;
        }

        public int getMaxCapacityCriticalCount() {
            return maxCapacityCriticalCount;
        }
    }
}
