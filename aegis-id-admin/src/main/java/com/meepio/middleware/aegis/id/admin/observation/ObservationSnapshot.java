package com.meepio.middleware.aegis.id.admin.observation;

import java.util.Objects;
import java.util.UUID;

/**
 * 生产观测报表的时间点快照。
 *
 * <p>快照只保存报表的汇总指标，不复制明细证据。这样既能支撑趋势分析，
 * 又避免每分钟把大量明细写入 DB；复盘明细时仍应回到当次完整报表或导出
 * 证据。</p>
 *
 * <p>核心口径：</p>
 * <ul>
 *   <li>confirmedDuplicateCount：已确认重复，是最高风险信号；</li>
 *   <li>duplicateRiskCount：疑似回退 / 重叠风险，不等同于已确认重号；</li>
 *   <li>estimatedSkippedIdCount：跳号上界估算，不能当作实际发号数；</li>
 *   <li>三个 available 字段说明数据源是否完整，false 时不做健康结论。</li>
 * </ul>
 */
public final class ObservationSnapshot {

    /** 快照 ID；由服务端生成，用于审计和幂等追踪。 */
    private final String snapshotId;

    /** 场景 ID；null 表示平台全量快照。 */
    private final String sceneId;

    /** 报表生成时间，也是趋势图的时间轴。 */
    private final long capturedAtMillis;

    /** 对账历史是否可用；false 时重复计数不完整。 */
    private final boolean reconciliationHistoryAvailable;

    /** 故障切换历史是否可用；false 时跳号计数不完整。 */
    private final boolean failoverHistoryAvailable;

    /** 恢复历史是否可用；false 时恢复延迟不完整。 */
    private final boolean recoveryHistoryAvailable;

    /** 已确认重复问题数量。 */
    private final int confirmedDuplicateCount;

    /** 疑似重复 / 回退风险数量。 */
    private final int duplicateRiskCount;

    /** 产生跳号估算的故障切换会话数量。 */
    private final int skipSessionCount;

    /** 跳号上界估算总和。 */
    private final long estimatedSkippedIdCount;

    /** 停滞或疑似停滞槽数量。 */
    private final int stalledSlotCount;

    /** 非终态 DB_ONLY 恢复会话数量。 */
    private final int activeRecoveryCount;

    /** 已成功恢复的 DB_ONLY 会话数量。 */
    private final int recoveredRecoveryCount;

    /** 已成功恢复会话中的最大耗时，单位毫秒。 */
    private final long maxRecoveryLatencyMillis;

    /** 容量 WARNING 槽数量。 */
    private final int capacityWarningCount;

    /** 容量 CRITICAL 或越界槽数量。 */
    private final int capacityCriticalCount;

    public ObservationSnapshot(String snapshotId,
                               String sceneId,
                               long capturedAtMillis,
                               boolean reconciliationHistoryAvailable,
                               boolean failoverHistoryAvailable,
                               boolean recoveryHistoryAvailable,
                               int confirmedDuplicateCount,
                               int duplicateRiskCount,
                               int skipSessionCount,
                               long estimatedSkippedIdCount,
                               int stalledSlotCount,
                               int activeRecoveryCount,
                               int recoveredRecoveryCount,
                               long maxRecoveryLatencyMillis,
                               int capacityWarningCount,
                               int capacityCriticalCount) {
        this.snapshotId = Objects.requireNonNull(snapshotId, "snapshotId");
        this.sceneId = sceneId;
        this.capturedAtMillis = capturedAtMillis;
        this.reconciliationHistoryAvailable = reconciliationHistoryAvailable;
        this.failoverHistoryAvailable = failoverHistoryAvailable;
        this.recoveryHistoryAvailable = recoveryHistoryAvailable;
        this.confirmedDuplicateCount = nonNegative(
                confirmedDuplicateCount, "confirmedDuplicateCount");
        this.duplicateRiskCount = nonNegative(
                duplicateRiskCount, "duplicateRiskCount");
        this.skipSessionCount = nonNegative(
                skipSessionCount, "skipSessionCount");
        this.estimatedSkippedIdCount = nonNegative(
                estimatedSkippedIdCount, "estimatedSkippedIdCount");
        this.stalledSlotCount = nonNegative(
                stalledSlotCount, "stalledSlotCount");
        this.activeRecoveryCount = nonNegative(
                activeRecoveryCount, "activeRecoveryCount");
        this.recoveredRecoveryCount = nonNegative(
                recoveredRecoveryCount, "recoveredRecoveryCount");
        this.maxRecoveryLatencyMillis = nonNegative(
                maxRecoveryLatencyMillis, "maxRecoveryLatencyMillis");
        this.capacityWarningCount = nonNegative(
                capacityWarningCount, "capacityWarningCount");
        this.capacityCriticalCount = nonNegative(
                capacityCriticalCount, "capacityCriticalCount");
    }

    /**
     * 从完整报表提取汇总快照。
     *
     * <p>snapshotId 由调用方生成，便于调度器在写库前就持有可追踪 ID；
     * 后续如引入调度任务执行表，可用该 ID 做幂等恢复。</p>
     */
    public static ObservationSnapshot fromReport(String snapshotId,
                                                 ObservationReport report) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        ObservationReport.Summary summary = report.getSummary();
        return new ObservationSnapshot(
                snapshotId,
                report.getSceneId(),
                report.getGeneratedAtMillis(),
                report.isReconciliationHistoryAvailable(),
                report.isFailoverHistoryAvailable(),
                report.isRecoveryHistoryAvailable(),
                summary.getConfirmedDuplicateCount(),
                summary.getDuplicateRiskCount(),
                summary.getSkipSessionCount(),
                summary.getEstimatedSkippedIdCount(),
                summary.getStalledSlotCount(),
                summary.getActiveRecoveryCount(),
                summary.getRecoveredRecoveryCount(),
                summary.getMaxRecoveryLatencyMillis(),
                summary.getCapacityWarningCount(),
                summary.getCapacityCriticalCount());
    }

    /** 生成服务端快照 ID。 */
    public static String newSnapshotId() {
        return UUID.randomUUID().toString();
    }

    public String getSnapshotId() {
        return snapshotId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public long getCapturedAtMillis() {
        return capturedAtMillis;
    }

    public boolean isReconciliationHistoryAvailable() {
        return reconciliationHistoryAvailable;
    }

    public boolean isFailoverHistoryAvailable() {
        return failoverHistoryAvailable;
    }

    public boolean isRecoveryHistoryAvailable() {
        return recoveryHistoryAvailable;
    }

    public int getConfirmedDuplicateCount() {
        return confirmedDuplicateCount;
    }

    public int getDuplicateRiskCount() {
        return duplicateRiskCount;
    }

    public int getSkipSessionCount() {
        return skipSessionCount;
    }

    public long getEstimatedSkippedIdCount() {
        return estimatedSkippedIdCount;
    }

    public int getStalledSlotCount() {
        return stalledSlotCount;
    }

    public int getActiveRecoveryCount() {
        return activeRecoveryCount;
    }

    public int getRecoveredRecoveryCount() {
        return recoveredRecoveryCount;
    }

    public long getMaxRecoveryLatencyMillis() {
        return maxRecoveryLatencyMillis;
    }

    public int getCapacityWarningCount() {
        return capacityWarningCount;
    }

    public int getCapacityCriticalCount() {
        return capacityCriticalCount;
    }

    private static int nonNegative(int value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }

    private static long nonNegative(long value, String name) {
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }
}
