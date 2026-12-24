package com.meepio.middleware.aegis.id.admin.observation;

import java.util.Collections;
import java.util.List;

/**
 * 生产观测报表快照。
 *
 * <p>该报表聚合四类持久化或权威观测数据：</p>
 * <ol>
 *   <li>对账执行记录：识别已确认重复和疑似回退风险；</li>
 *   <li>DB_ONLY 故障切换会话：估算永久跳过的未确认尾部；</li>
 *   <li>DB_ONLY 恢复会话：观察恢复耗时和仍在执行的恢复；</li>
 *   <li>DB 场景与槽状态：识别停滞槽和槽容量水位。</li>
 * </ol>
 *
 * <p>所有字段都是只读观测值。报表不能修改槽状态，也不能把估算的跳号数
 * 当成实际发号数；恢复决策仍必须读取权威状态和完整审计证据。</p>
 */
public final class ObservationReport {

    /** 报表生成时间，毫秒时间戳。 */
    private final long generatedAtMillis;

    /** 查询时的场景过滤；null 表示全部场景。 */
    private final String sceneId;

    /** 本次聚合读取的证据历史条数上限。 */
    private final int historyLimit;

    /** 本次覆盖的场景数。 */
    private final int sceneCount;

    /** 本次覆盖的逻辑槽数量。 */
    private final int slotCount;

    /** 对账报告存储是否可用；false 时“无重复记录”不能解释为健康。 */
    private final boolean reconciliationHistoryAvailable;

    /** 故障切换会话存储是否可用；false 时跳号视图不完整。 */
    private final boolean failoverHistoryAvailable;

    /** 恢复会话存储是否可用；false 时恢复延迟视图不完整。 */
    private final boolean recoveryHistoryAvailable;

    /** 汇总计数，便于值班先看全局风险，再下钻明细。 */
    private final Summary summary;

    /** 重复与疑似重复明细。confirmed=true 才是已确认重复。 */
    private final List<DuplicateFinding> duplicates;

    /** DB_ONLY 提升后的永久跳号估算明细。 */
    private final List<SkipFinding> skips;

    /** 停滞或疑似停滞槽明细。 */
    private final List<StallFinding> stalls;

    /** DB_ONLY 恢复会话耗时明细。 */
    private final List<RecoveryFinding> recoveries;

    /** 槽容量水位明细。 */
    private final List<CapacityFinding> capacities;

    public ObservationReport(long generatedAtMillis,
                             String sceneId,
                             int historyLimit,
                             int sceneCount,
                             int slotCount,
                             boolean reconciliationHistoryAvailable,
                             boolean failoverHistoryAvailable,
                             boolean recoveryHistoryAvailable,
                             Summary summary,
                             List<DuplicateFinding> duplicates,
                             List<SkipFinding> skips,
                             List<StallFinding> stalls,
                             List<RecoveryFinding> recoveries,
                             List<CapacityFinding> capacities) {
        this.generatedAtMillis = generatedAtMillis;
        this.sceneId = sceneId;
        this.historyLimit = historyLimit;
        this.sceneCount = sceneCount;
        this.slotCount = slotCount;
        this.reconciliationHistoryAvailable = reconciliationHistoryAvailable;
        this.failoverHistoryAvailable = failoverHistoryAvailable;
        this.recoveryHistoryAvailable = recoveryHistoryAvailable;
        this.summary = summary;
        this.duplicates = Collections.unmodifiableList(duplicates);
        this.skips = Collections.unmodifiableList(skips);
        this.stalls = Collections.unmodifiableList(stalls);
        this.recoveries = Collections.unmodifiableList(recoveries);
        this.capacities = Collections.unmodifiableList(capacities);
    }

    public long getGeneratedAtMillis() {
        return generatedAtMillis;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getHistoryLimit() {
        return historyLimit;
    }

    public int getSceneCount() {
        return sceneCount;
    }

    public int getSlotCount() {
        return slotCount;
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

    public Summary getSummary() {
        return summary;
    }

    public List<DuplicateFinding> getDuplicates() {
        return duplicates;
    }

    public List<SkipFinding> getSkips() {
        return skips;
    }

    public List<StallFinding> getStalls() {
        return stalls;
    }

    public List<RecoveryFinding> getRecoveries() {
        return recoveries;
    }

    public List<CapacityFinding> getCapacities() {
        return capacities;
    }

    /** 报表汇总。所有计数只描述本次查询窗口，不代表平台全量历史。 */
    public static final class Summary {
        /** 已确认重复问题数量。 */
        private final int confirmedDuplicateCount;
        /** 疑似回退 / 重叠风险数量，不等同于已确认重号。 */
        private final int duplicateRiskCount;
        /** 产生永久跳号估算的故障切换会话数量。 */
        private final int skipSessionCount;
        /** 各会话跳号估算值之和，是上界估算，不是精确已跳过 ID 数。 */
        private final long estimatedSkippedIdCount;
        /** 停滞或疑似停滞槽数量。 */
        private final int stalledSlotCount;
        /** 当前处于非终态的 DB_ONLY 恢复会话数量。 */
        private final int activeRecoveryCount;
        /** 已成功恢复的会话数量。 */
        private final int recoveredRecoveryCount;
        /** 已成功恢复会话中的最大耗时。 */
        private final long maxRecoveryLatencyMillis;
        /** 容量进入 WARNING 水位的槽数量。 */
        private final int capacityWarningCount;
        /** 容量进入 CRITICAL 水位或越界的槽数量。 */
        private final int capacityCriticalCount;

        public Summary(int confirmedDuplicateCount,
                       int duplicateRiskCount,
                       int skipSessionCount,
                       long estimatedSkippedIdCount,
                       int stalledSlotCount,
                       int activeRecoveryCount,
                       int recoveredRecoveryCount,
                       long maxRecoveryLatencyMillis,
                       int capacityWarningCount,
                       int capacityCriticalCount) {
            this.confirmedDuplicateCount = confirmedDuplicateCount;
            this.duplicateRiskCount = duplicateRiskCount;
            this.skipSessionCount = skipSessionCount;
            this.estimatedSkippedIdCount = estimatedSkippedIdCount;
            this.stalledSlotCount = stalledSlotCount;
            this.activeRecoveryCount = activeRecoveryCount;
            this.recoveredRecoveryCount = recoveredRecoveryCount;
            this.maxRecoveryLatencyMillis = maxRecoveryLatencyMillis;
            this.capacityWarningCount = capacityWarningCount;
            this.capacityCriticalCount = capacityCriticalCount;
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
    }

    /**
     * 重复或疑似重复证据。
     *
     * <p>confirmed 只能由业务样本重复、业务 range 重叠或 DB 活动授权重叠
     * 等稳定错误码触发。Redis 回退类错误只作为风险指标，不能被包装成
     * “已确认重号”。</p>
     */
    public static final class DuplicateFinding {
        private final String reportId;
        private final String sceneId;
        private final int slotId;
        private final long detectedAtMillis;
        private final String issueCode;
        private final String severity;
        private final boolean confirmed;
        private final String message;
        private final String expected;
        private final String observed;

        public DuplicateFinding(String reportId,
                                String sceneId,
                                int slotId,
                                long detectedAtMillis,
                                String issueCode,
                                String severity,
                                boolean confirmed,
                                String message,
                                String expected,
                                String observed) {
            this.reportId = reportId;
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.detectedAtMillis = detectedAtMillis;
            this.issueCode = issueCode;
            this.severity = severity;
            this.confirmed = confirmed;
            this.message = message;
            this.expected = expected;
            this.observed = observed;
        }

        public String getReportId() {
            return reportId;
        }

        public String getSceneId() {
            return sceneId;
        }

        public int getSlotId() {
            return slotId;
        }

        public long getDetectedAtMillis() {
            return detectedAtMillis;
        }

        public String getIssueCode() {
            return issueCode;
        }

        public String getSeverity() {
            return severity;
        }

        public boolean isConfirmed() {
            return confirmed;
        }

        public String getMessage() {
            return message;
        }

        public String getExpected() {
            return expected;
        }

        public String getObserved() {
            return observed;
        }
    }

    /**
     * 一次 DB_ONLY 提升造成的跳号估算。
     *
     * <p>{@code estimatedSkippedCount = safeAuthorizedEnd - dbAuthorizedEnd}。
     * 这是安全前沿超过 DB 初始证据的上界估算；其中可能包含尚未实际发出
     * 的号码，因此不能用于回收或精确容量扣减。</p>
     */
    public static final class SkipFinding {
        private final String sessionId;
        private final String sceneId;
        private final int slotId;
        private final long expectedEpoch;
        private final long promotedEpoch;
        private final long dbAuthorizedEnd;
        private final long safeAuthorizedEnd;
        private final long estimatedSkippedCount;
        private final long promotedAtMillis;

        public SkipFinding(String sessionId,
                           String sceneId,
                           int slotId,
                           long expectedEpoch,
                           long promotedEpoch,
                           long dbAuthorizedEnd,
                           long safeAuthorizedEnd,
                           long estimatedSkippedCount,
                           long promotedAtMillis) {
            this.sessionId = sessionId;
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.expectedEpoch = expectedEpoch;
            this.promotedEpoch = promotedEpoch;
            this.dbAuthorizedEnd = dbAuthorizedEnd;
            this.safeAuthorizedEnd = safeAuthorizedEnd;
            this.estimatedSkippedCount = estimatedSkippedCount;
            this.promotedAtMillis = promotedAtMillis;
        }

        public String getSessionId() {
            return sessionId;
        }

        public String getSceneId() {
            return sceneId;
        }

        public int getSlotId() {
            return slotId;
        }

        public long getExpectedEpoch() {
            return expectedEpoch;
        }

        public long getPromotedEpoch() {
            return promotedEpoch;
        }

        public long getDbAuthorizedEnd() {
            return dbAuthorizedEnd;
        }

        public long getSafeAuthorizedEnd() {
            return safeAuthorizedEnd;
        }

        public long getEstimatedSkippedCount() {
            return estimatedSkippedCount;
        }

        public long getPromotedAtMillis() {
            return promotedAtMillis;
        }
    }

    /** 停滞或疑似停滞槽。reasons 保留全部触发原因，便于值班分层处置。 */
    public static final class StallFinding {
        private final String sceneId;
        private final int slotId;
        private final String runtimeState;
        private final long epoch;
        private final long routeVersion;
        private final List<String> reasons;
        private final Long lastReconciliationAtMillis;
        private final long lastReconciliationAgeMillis;

        public StallFinding(String sceneId,
                            int slotId,
                            String runtimeState,
                            long epoch,
                            long routeVersion,
                            List<String> reasons,
                            Long lastReconciliationAtMillis,
                            long lastReconciliationAgeMillis) {
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.runtimeState = runtimeState;
            this.epoch = epoch;
            this.routeVersion = routeVersion;
            this.reasons = Collections.unmodifiableList(reasons);
            this.lastReconciliationAtMillis = lastReconciliationAtMillis;
            this.lastReconciliationAgeMillis = lastReconciliationAgeMillis;
        }

        public String getSceneId() {
            return sceneId;
        }

        public int getSlotId() {
            return slotId;
        }

        public String getRuntimeState() {
            return runtimeState;
        }

        public long getEpoch() {
            return epoch;
        }

        public long getRouteVersion() {
            return routeVersion;
        }

        public List<String> getReasons() {
            return reasons;
        }

        public Long getLastReconciliationAtMillis() {
            return lastReconciliationAtMillis;
        }

        public long getLastReconciliationAgeMillis() {
            return lastReconciliationAgeMillis;
        }
    }

    /**
     * DB_ONLY 恢复会话观测。
     *
     * <p>非终态会话展示 elapsedMillis；终态会话展示 latencyMillis。
     * 只有 RECOVERED 表示恢复成功，CANCELED / FAILED 是处置结果，
     * 不能计入成功恢复延迟。</p>
     */
    public static final class RecoveryFinding {
        private final String sessionId;
        private final String sceneId;
        private final int slotId;
        private final String status;
        private final boolean terminal;
        private final boolean recovered;
        private final long createdAtMillis;
        private final long updatedAtMillis;
        private final Long elapsedMillis;
        private final Long latencyMillis;
        private final String errorMessage;

        public RecoveryFinding(String sessionId,
                               String sceneId,
                               int slotId,
                               String status,
                               boolean terminal,
                               boolean recovered,
                               long createdAtMillis,
                               long updatedAtMillis,
                               Long elapsedMillis,
                               Long latencyMillis,
                               String errorMessage) {
            this.sessionId = sessionId;
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.status = status;
            this.terminal = terminal;
            this.recovered = recovered;
            this.createdAtMillis = createdAtMillis;
            this.updatedAtMillis = updatedAtMillis;
            this.elapsedMillis = elapsedMillis;
            this.latencyMillis = latencyMillis;
            this.errorMessage = errorMessage;
        }

        public String getSessionId() {
            return sessionId;
        }

        public String getSceneId() {
            return sceneId;
        }

        public int getSlotId() {
            return slotId;
        }

        public String getStatus() {
            return status;
        }

        public boolean isTerminal() {
            return terminal;
        }

        public boolean isRecovered() {
            return recovered;
        }

        public long getCreatedAtMillis() {
            return createdAtMillis;
        }

        public long getUpdatedAtMillis() {
            return updatedAtMillis;
        }

        public Long getElapsedMillis() {
            return elapsedMillis;
        }

        public Long getLatencyMillis() {
            return latencyMillis;
        }

        public String getErrorMessage() {
            return errorMessage;
        }
    }

    /**
     * 槽容量水位。
     *
     * <p>容量按“已预占即消耗”计算：used 取 initialLocalSeq、currentSeq
     * 和 authorizedEnd 的最大值。JVM 观测值只用于展示，不能降低权威
     * authorizedEnd 带来的容量消耗。</p>
     */
    public static final class CapacityFinding {
        private final String sceneId;
        private final int slotId;
        private final String mode;
        private final String layout;
        private final String runtimeState;
        private final long currentSeq;
        private final long authorizedEnd;
        private final long maxSequence;
        private final long capacityBasis;
        private final long usedSequence;
        private final long remainingSequence;
        private final long authorizedRemainingSequence;
        private final long localUnconsumedSequence;
        private final double usagePercent;
        private final boolean overCapacity;
        private final String level;

        public CapacityFinding(String sceneId,
                               int slotId,
                               String mode,
                               String layout,
                               String runtimeState,
                               long currentSeq,
                               long authorizedEnd,
                               long maxSequence,
                               long capacityBasis,
                               long usedSequence,
                               long remainingSequence,
                               long authorizedRemainingSequence,
                               long localUnconsumedSequence,
                               double usagePercent,
                               boolean overCapacity,
                               String level) {
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.mode = mode;
            this.layout = layout;
            this.runtimeState = runtimeState;
            this.currentSeq = currentSeq;
            this.authorizedEnd = authorizedEnd;
            this.maxSequence = maxSequence;
            this.capacityBasis = capacityBasis;
            this.usedSequence = usedSequence;
            this.remainingSequence = remainingSequence;
            this.authorizedRemainingSequence = authorizedRemainingSequence;
            this.localUnconsumedSequence = localUnconsumedSequence;
            this.usagePercent = usagePercent;
            this.overCapacity = overCapacity;
            this.level = level;
        }

        public String getSceneId() {
            return sceneId;
        }

        public int getSlotId() {
            return slotId;
        }

        public String getMode() {
            return mode;
        }

        public String getLayout() {
            return layout;
        }

        public String getRuntimeState() {
            return runtimeState;
        }

        public long getCurrentSeq() {
            return currentSeq;
        }

        public long getAuthorizedEnd() {
            return authorizedEnd;
        }

        public long getMaxSequence() {
            return maxSequence;
        }

        public long getCapacityBasis() {
            return capacityBasis;
        }

        public long getUsedSequence() {
            return usedSequence;
        }

        public long getRemainingSequence() {
            return remainingSequence;
        }

        public long getAuthorizedRemainingSequence() {
            return authorizedRemainingSequence;
        }

        public long getLocalUnconsumedSequence() {
            return localUnconsumedSequence;
        }

        public double getUsagePercent() {
            return usagePercent;
        }

        public boolean isOverCapacity() {
            return overCapacity;
        }

        public String getLevel() {
            return level;
        }
    }
}
