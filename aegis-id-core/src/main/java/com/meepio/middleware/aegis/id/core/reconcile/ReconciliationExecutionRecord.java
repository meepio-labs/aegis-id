package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次对账任务的执行记录。
 *
 * <p>该对象用于管理后台列表、指标统计和事后审计。它是对账执行的观测值，
 * 不是 DB 权威状态，也不能参与任何恢复决策。</p>
 */
public final class ReconciliationExecutionRecord {
    /** 对账报告 ID，全局唯一，用于详情查询和指标关联。 */
    private final String reportId;
    /** 被对账的场景 ID。 */
    private final String sceneId;
    /** 被对账的逻辑槽 ID。 */
    private final int slotId;
    /** 本次对账开始时间，毫秒时间戳。 */
    private final long startedAtMillis;
    /** 本次对账结束时间，毫秒时间戳。 */
    private final long finishedAtMillis;
    /** 本次对账耗时，毫秒。 */
    private final long durationMillis;
    /** 执行状态：SUCCESS / FAILED。 */
    private final ReconciliationExecutionStatus status;
    /** 槽状态是否健康：SUCCESS 时来自报告；FAILED 时固定 false。 */
    private final boolean healthy;
    /** 是否包含 CRITICAL 差异；FAILED 时固定 false，失败应看 errorMessage。 */
    private final boolean critical;
    /** INFO 差异数量。 */
    private final int infoCount;
    /** WARN 差异数量。 */
    private final int warnCount;
    /** CRITICAL 差异数量。 */
    private final int criticalCount;
    /** 结构化差异明细；FAILED 时为空列表。 */
    private final List<ReconciliationIssue> issues;
    /** 执行失败原因；SUCCESS 时为 null。 */
    private final String errorMessage;

    private ReconciliationExecutionRecord(String reportId, String sceneId, int slotId,
            long startedAtMillis, long finishedAtMillis,
            ReconciliationExecutionStatus status, boolean healthy, boolean critical,
            int infoCount, int warnCount, int criticalCount,
            List<ReconciliationIssue> issues, String errorMessage) {
        this.reportId = reportId;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.startedAtMillis = startedAtMillis;
        this.finishedAtMillis = finishedAtMillis;
        this.durationMillis = Math.max(0L, finishedAtMillis - startedAtMillis);
        this.status = status;
        this.healthy = healthy;
        this.critical = critical;
        this.infoCount = infoCount;
        this.warnCount = warnCount;
        this.criticalCount = criticalCount;
        this.issues = Collections.unmodifiableList(
                new ArrayList<ReconciliationIssue>(issues));
        this.errorMessage = errorMessage;
    }

    /**
     * 创建一次成功执行的记录。
     *
     * @param reportId 报告 ID
     * @param report 对账器生成的报告
     * @param startedAtMillis 开始时间
     * @param finishedAtMillis 结束时间
     * @return 不可变执行记录
     */
    public static ReconciliationExecutionRecord success(String reportId,
            ReconciliationReport report, long startedAtMillis, long finishedAtMillis) {
        if (reportId == null || reportId.trim().isEmpty()) {
            throw new IllegalArgumentException("reportId must not be blank");
        }
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        int infoCount = 0;
        int warnCount = 0;
        int criticalCount = 0;
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getSeverity() == ReconciliationSeverity.INFO) {
                infoCount++;
            } else if (issue.getSeverity() == ReconciliationSeverity.WARN) {
                warnCount++;
            } else {
                criticalCount++;
            }
        }
        return new ReconciliationExecutionRecord(reportId, report.getSceneId(),
                report.getSlotId(), startedAtMillis, finishedAtMillis,
                ReconciliationExecutionStatus.SUCCESS, report.isHealthy(),
                report.hasCritical(), infoCount, warnCount, criticalCount,
                report.getIssues(), null);
    }

    /**
     * 创建一次失败执行的记录。
     *
     * @param reportId 报告 ID
     * @param sceneId 场景 ID
     * @param slotId 槽 ID
     * @param startedAtMillis 开始时间
     * @param finishedAtMillis 结束时间
     * @param errorMessage 异常摘要
     * @return 不可变执行记录
     */
    public static ReconciliationExecutionRecord failure(String reportId, String sceneId,
            int slotId, long startedAtMillis, long finishedAtMillis,
            String errorMessage) {
        if (reportId == null || reportId.trim().isEmpty()) {
            throw new IllegalArgumentException("reportId must not be blank");
        }
        return new ReconciliationExecutionRecord(reportId, sceneId, slotId,
                startedAtMillis, finishedAtMillis,
                ReconciliationExecutionStatus.FAILED, false, false, 0, 0, 0,
                Collections.<ReconciliationIssue>emptyList(), errorMessage);
    }

    /**
     * 从持久化存储恢复一条完整执行记录。
     *
     * <p>DB / 审计平台在读取记录时会拿到已拆开的摘要与差异明细。
     * 该工厂把它们重新组装成不可变领域对象，供管理后台和指标层使用。</p>
     *
     * @param reportId 报告 ID
     * @param sceneId 场景 ID
     * @param slotId 槽 ID
     * @param startedAtMillis 开始时间
     * @param finishedAtMillis 结束时间
     * @param status 执行状态
     * @param healthy 是否健康
     * @param critical 是否包含严重差异
     * @param infoCount INFO 差异数量
     * @param warnCount WARN 差异数量
     * @param criticalCount CRITICAL 差异数量
     * @param issues 结构化差异明细
     * @param errorMessage 失败原因
     * @return 不可变执行记录
     */
    public static ReconciliationExecutionRecord restore(String reportId,
            String sceneId, int slotId, long startedAtMillis, long finishedAtMillis,
            ReconciliationExecutionStatus status, boolean healthy, boolean critical,
            int infoCount, int warnCount, int criticalCount,
            List<ReconciliationIssue> issues, String errorMessage) {
        if (reportId == null || reportId.trim().isEmpty()) {
            throw new IllegalArgumentException("reportId must not be blank");
        }
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
        if (issues == null) {
            issues = Collections.emptyList();
        }
        return new ReconciliationExecutionRecord(reportId, sceneId, slotId,
                startedAtMillis, finishedAtMillis, status, healthy, critical,
                infoCount, warnCount, criticalCount, issues, errorMessage);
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

    public long getStartedAtMillis() {
        return startedAtMillis;
    }

    public long getFinishedAtMillis() {
        return finishedAtMillis;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public ReconciliationExecutionStatus getStatus() {
        return status;
    }

    public boolean isHealthy() {
        return healthy;
    }

    public boolean isCritical() {
        return critical;
    }

    public int getInfoCount() {
        return infoCount;
    }

    public int getWarnCount() {
        return warnCount;
    }

    public int getCriticalCount() {
        return criticalCount;
    }

    public int getIssueCount() {
        return issues.size();
    }

    public List<ReconciliationIssue> getIssues() {
        return issues;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
