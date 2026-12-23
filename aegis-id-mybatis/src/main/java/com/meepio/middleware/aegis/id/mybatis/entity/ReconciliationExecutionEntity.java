package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_reconciliation_execution} 表的 MyBatis 映射对象。
 *
 * <p>该表保存一次对账执行的摘要。它只服务观测、审计和管理后台查询，
 * 不参与发号决策，也不能作为恢复依据。</p>
 */
public class ReconciliationExecutionEntity {
    /** 对账报告唯一 ID，对应执行记录主键。 */
    private String reportId;
    /** 被对账的场景 ID。 */
    private String sceneId;
    /** 被对账的逻辑槽 ID。 */
    private Integer slotId;
    /** 对账开始时间。 */
    private Date startedAt;
    /** 对账结束时间。 */
    private Date finishedAt;
    /** 执行耗时，单位毫秒。 */
    private long durationMillis;
    /** 执行状态：SUCCESS / FAILED。 */
    private String executionStatus;
    /** 槽是否健康；SUCCESS 时来自报告，FAILED 时固定 false。 */
    private boolean healthy;
    /** 是否包含 CRITICAL 差异。 */
    private boolean critical;
    /** INFO 差异数量。 */
    private int infoCount;
    /** WARN 差异数量。 */
    private int warnCount;
    /** CRITICAL 差异数量。 */
    private int criticalCount;
    /** 差异总数。 */
    private int issueCount;
    /** 失败原因；SUCCESS 时为 null。 */
    private String errorMessage;

    public String getReportId() {
        return reportId;
    }

    public void setReportId(String reportId) {
        this.reportId = reportId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public void setSlotId(Integer slotId) {
        this.slotId = slotId;
    }

    public Date getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Date startedAt) {
        this.startedAt = startedAt;
    }

    public Date getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Date finishedAt) {
        this.finishedAt = finishedAt;
    }

    public long getDurationMillis() {
        return durationMillis;
    }

    public void setDurationMillis(long durationMillis) {
        this.durationMillis = durationMillis;
    }

    public String getExecutionStatus() {
        return executionStatus;
    }

    public void setExecutionStatus(String executionStatus) {
        this.executionStatus = executionStatus;
    }

    public boolean isHealthy() {
        return healthy;
    }

    public void setHealthy(boolean healthy) {
        this.healthy = healthy;
    }

    public boolean isCritical() {
        return critical;
    }

    public void setCritical(boolean critical) {
        this.critical = critical;
    }

    public int getInfoCount() {
        return infoCount;
    }

    public void setInfoCount(int infoCount) {
        this.infoCount = infoCount;
    }

    public int getWarnCount() {
        return warnCount;
    }

    public void setWarnCount(int warnCount) {
        this.warnCount = warnCount;
    }

    public int getCriticalCount() {
        return criticalCount;
    }

    public void setCriticalCount(int criticalCount) {
        this.criticalCount = criticalCount;
    }

    public int getIssueCount() {
        return issueCount;
    }

    public void setIssueCount(int issueCount) {
        this.issueCount = issueCount;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }
}
