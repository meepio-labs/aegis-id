package com.meepio.middleware.aegis.id.admin.observation;

import java.util.ArrayList;
import java.util.List;

/**
 * 生产观测趋势服务。
 *
 * <p>趋势服务只做时间桶聚合，不修改快照，也不推导处置动作。若窗口内
 * 没有快照，返回空点列表并保留 dataComplete 的真实值，调用方必须把
 * “没有数据”和“指标为零”区分开。</p>
 */
public final class ObservationTrendService {

    /** 快照存储。 */
    private final ObservationSnapshotStore store;

    public ObservationTrendService(ObservationSnapshotStore store) {
        if (store == null) {
            throw new IllegalArgumentException("snapshot store must not be null");
        }
        this.store = store;
    }

    /**
     * 生成趋势报表。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验窗口、桶宽度和快照上限；</li>
     *   <li>从存储读取窗口内快照，存储保证时间升序；</li>
     *   <li>按 floor(capturedAt / bucketMillis) 分桶；</li>
     *   <li>每个桶保留最后一条快照，并计算各风险指标的峰值；</li>
     *   <li>汇总数据源完整性并返回不可变报表。</li>
     * </ol>
     */
    public ObservationTrendReport trend(String sceneId,
                                        long fromMillis,
                                        long toMillis,
                                        long bucketMillis,
                                        int limit) {
        if (toMillis <= fromMillis) {
            throw new IllegalArgumentException(
                    "trend toMillis must be greater than fromMillis");
        }
        if (bucketMillis <= 0L) {
            throw new IllegalArgumentException("bucketMillis must be positive");
        }
        if (limit <= 0 || limit > 10000) {
            throw new IllegalArgumentException(
                    "snapshot limit must be between 1 and 10000");
        }
        List<ObservationSnapshot> snapshots = store.list(
                new ObservationSnapshotQuery(sceneId, fromMillis, toMillis,
                        limit));

        List<ObservationTrendReport.TrendPoint> points =
                new ArrayList<ObservationTrendReport.TrendPoint>();
        boolean dataComplete = true;
        long currentBucketStart = Long.MIN_VALUE;
        int currentCount = 0;
        ObservationSnapshot latest = null;
        int maxConfirmed = 0;
        int maxRisk = 0;
        long maxSkipped = 0L;
        int maxStalled = 0;
        long maxRecovery = 0L;
        int maxCapacityWarning = 0;
        int maxCapacityCritical = 0;

        for (ObservationSnapshot snapshot : snapshots) {
            if (!snapshot.isReconciliationHistoryAvailable()
                    || !snapshot.isFailoverHistoryAvailable()
                    || !snapshot.isRecoveryHistoryAvailable()) {
                dataComplete = false;
            }
            long bucketStart = snapshot.getCapturedAtMillis()
                    - snapshot.getCapturedAtMillis() % bucketMillis;
            if (bucketStart != currentBucketStart && latest != null) {
                points.add(new ObservationTrendReport.TrendPoint(
                        currentBucketStart, currentCount, latest, maxConfirmed,
                        maxRisk, maxSkipped, maxStalled, maxRecovery,
                        maxCapacityWarning, maxCapacityCritical));
            }
            if (bucketStart != currentBucketStart) {
                currentBucketStart = bucketStart;
                currentCount = 0;
                maxConfirmed = 0;
                maxRisk = 0;
                maxSkipped = 0L;
                maxStalled = 0;
                maxRecovery = 0L;
                maxCapacityWarning = 0;
                maxCapacityCritical = 0;
            }
            currentCount++;
            latest = snapshot;
            maxConfirmed = Math.max(maxConfirmed,
                    snapshot.getConfirmedDuplicateCount());
            maxRisk = Math.max(maxRisk, snapshot.getDuplicateRiskCount());
            maxSkipped = Math.max(maxSkipped,
                    snapshot.getEstimatedSkippedIdCount());
            maxStalled = Math.max(maxStalled, snapshot.getStalledSlotCount());
            maxRecovery = Math.max(maxRecovery,
                    snapshot.getMaxRecoveryLatencyMillis());
            maxCapacityWarning = Math.max(maxCapacityWarning,
                    snapshot.getCapacityWarningCount());
            maxCapacityCritical = Math.max(maxCapacityCritical,
                    snapshot.getCapacityCriticalCount());
        }
        if (latest != null) {
            points.add(new ObservationTrendReport.TrendPoint(
                    currentBucketStart, currentCount, latest, maxConfirmed,
                    maxRisk, maxSkipped, maxStalled, maxRecovery,
                    maxCapacityWarning, maxCapacityCritical));
        }

        return new ObservationTrendReport(sceneId, fromMillis, toMillis,
                bucketMillis, snapshots.size(), dataComplete, points);
    }
}
