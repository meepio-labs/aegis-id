package com.meepio.middleware.aegis.id.admin.business.entity;

import java.util.Date;

/**
 * {@code id_business_reconciliation_report} 表的 MyBatis 映射对象。
 *
 * <p>摘要表保存业务抽样对账的统计信息，明细差异单独保存在
 * {@code id_business_reconciliation_issue}。列表页只读取本表，详情页按
 * reportId 再读取差异，避免一次查询拖出大字段。</p>
 */
public class BusinessIdSampleReportEntity {
    /** 报告 ID，全局唯一。 */
    private String reportId;
    /** 被对账的场景 ID。 */
    private String sceneId;
    /** 场景模式：UNIQUE_TREND / STRICT_CONTIGUOUS。 */
    private String sceneMode;
    /** 样本来源名称，用于区分业务库、消息日志等采样端。 */
    private String sourceName;
    /** 本次实际参与校验的样本数量。 */
    private int sampleCount;
    /** 报告生成时间。 */
    private Date checkedAt;
    /** 是否健康：无 WARN / CRITICAL 时为 true。 */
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
    /** 报告落库时间，与业务 checkedAt 分开存储。 */
    private Date recordedAt;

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

    public String getSceneMode() {
        return sceneMode;
    }

    public void setSceneMode(String sceneMode) {
        this.sceneMode = sceneMode;
    }

    public String getSourceName() {
        return sourceName;
    }

    public void setSourceName(String sourceName) {
        this.sourceName = sourceName;
    }

    public int getSampleCount() {
        return sampleCount;
    }

    public void setSampleCount(int sampleCount) {
        this.sampleCount = sampleCount;
    }

    public Date getCheckedAt() {
        return checkedAt;
    }

    public void setCheckedAt(Date checkedAt) {
        this.checkedAt = checkedAt;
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

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
