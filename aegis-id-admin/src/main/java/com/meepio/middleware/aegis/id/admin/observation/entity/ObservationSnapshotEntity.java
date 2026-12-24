package com.meepio.middleware.aegis.id.admin.observation.entity;

import java.util.Date;

/**
 * {@code id_observation_snapshot} 表的 MyBatis 映射对象。
 *
 * <p>该表只保存汇总指标，不保存重复、跳号和停滞明细。原因是快照通常按
 * 分钟级写入，明细会让表快速膨胀；趋势页只负责定位异常窗口，复盘仍读取
 * 完整观测报表和导出证据。</p>
 */
public class ObservationSnapshotEntity {
    /** 服务端生成的快照 ID，主键。 */
    private String snapshotId;
    /** 场景 ID；NULL 表示平台全量快照。 */
    private String sceneId;
    /** 报表生成时间，毫秒时间戳。 */
    private long capturedAtMillis;
    /** 对账历史是否可用。 */
    private boolean reconciliationHistoryAvailable;
    /** 故障切换历史是否可用。 */
    private boolean failoverHistoryAvailable;
    /** 恢复历史是否可用。 */
    private boolean recoveryHistoryAvailable;
    /** 已确认重复问题数量。 */
    private int confirmedDuplicateCount;
    /** 疑似重复 / 回退风险数量。 */
    private int duplicateRiskCount;
    /** 跳号估算会话数量。 */
    private int skipSessionCount;
    /** 跳号上界估算总和。 */
    private long estimatedSkippedIdCount;
    /** 停滞或疑似停滞槽数量。 */
    private int stalledSlotCount;
    /** 非终态恢复会话数量。 */
    private int activeRecoveryCount;
    /** 已成功恢复会话数量。 */
    private int recoveredRecoveryCount;
    /** 窗口内最大恢复耗时，单位毫秒。 */
    private long maxRecoveryLatencyMillis;
    /** 容量 WARNING 槽数量。 */
    private int capacityWarningCount;
    /** 容量 CRITICAL 或越界槽数量。 */
    private int capacityCriticalCount;
    /** 记录落库时间。 */
    private Date recordedAt;

    public String getSnapshotId() {
        return snapshotId;
    }

    public void setSnapshotId(String snapshotId) {
        this.snapshotId = snapshotId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public long getCapturedAtMillis() {
        return capturedAtMillis;
    }

    public void setCapturedAtMillis(long capturedAtMillis) {
        this.capturedAtMillis = capturedAtMillis;
    }

    public boolean isReconciliationHistoryAvailable() {
        return reconciliationHistoryAvailable;
    }

    public void setReconciliationHistoryAvailable(
            boolean reconciliationHistoryAvailable) {
        this.reconciliationHistoryAvailable = reconciliationHistoryAvailable;
    }

    public boolean isFailoverHistoryAvailable() {
        return failoverHistoryAvailable;
    }

    public void setFailoverHistoryAvailable(boolean failoverHistoryAvailable) {
        this.failoverHistoryAvailable = failoverHistoryAvailable;
    }

    public boolean isRecoveryHistoryAvailable() {
        return recoveryHistoryAvailable;
    }

    public void setRecoveryHistoryAvailable(boolean recoveryHistoryAvailable) {
        this.recoveryHistoryAvailable = recoveryHistoryAvailable;
    }

    public int getConfirmedDuplicateCount() {
        return confirmedDuplicateCount;
    }

    public void setConfirmedDuplicateCount(int confirmedDuplicateCount) {
        this.confirmedDuplicateCount = confirmedDuplicateCount;
    }

    public int getDuplicateRiskCount() {
        return duplicateRiskCount;
    }

    public void setDuplicateRiskCount(int duplicateRiskCount) {
        this.duplicateRiskCount = duplicateRiskCount;
    }

    public int getSkipSessionCount() {
        return skipSessionCount;
    }

    public void setSkipSessionCount(int skipSessionCount) {
        this.skipSessionCount = skipSessionCount;
    }

    public long getEstimatedSkippedIdCount() {
        return estimatedSkippedIdCount;
    }

    public void setEstimatedSkippedIdCount(long estimatedSkippedIdCount) {
        this.estimatedSkippedIdCount = estimatedSkippedIdCount;
    }

    public int getStalledSlotCount() {
        return stalledSlotCount;
    }

    public void setStalledSlotCount(int stalledSlotCount) {
        this.stalledSlotCount = stalledSlotCount;
    }

    public int getActiveRecoveryCount() {
        return activeRecoveryCount;
    }

    public void setActiveRecoveryCount(int activeRecoveryCount) {
        this.activeRecoveryCount = activeRecoveryCount;
    }

    public int getRecoveredRecoveryCount() {
        return recoveredRecoveryCount;
    }

    public void setRecoveredRecoveryCount(int recoveredRecoveryCount) {
        this.recoveredRecoveryCount = recoveredRecoveryCount;
    }

    public long getMaxRecoveryLatencyMillis() {
        return maxRecoveryLatencyMillis;
    }

    public void setMaxRecoveryLatencyMillis(long maxRecoveryLatencyMillis) {
        this.maxRecoveryLatencyMillis = maxRecoveryLatencyMillis;
    }

    public int getCapacityWarningCount() {
        return capacityWarningCount;
    }

    public void setCapacityWarningCount(int capacityWarningCount) {
        this.capacityWarningCount = capacityWarningCount;
    }

    public int getCapacityCriticalCount() {
        return capacityCriticalCount;
    }

    public void setCapacityCriticalCount(int capacityCriticalCount) {
        this.capacityCriticalCount = capacityCriticalCount;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
