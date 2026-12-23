package com.meepio.middleware.aegis.id.mybatis.entity;

/**
 * {@code id_reconciliation_issue} 表的 MyBatis 映射对象。
 *
 * <p>差异明细和执行摘要分表保存，便于管理后台先分页加载摘要，
 * 再按 reportId 精确展开差异，避免列表页拖出大字段。</p>
 */
public class ReconciliationIssueEntity {
    /** 所属报告 ID。 */
    private String reportId;
    /** 同一报告内的差异序号，从 0 开始，用于恢复原始顺序。 */
    private int issueSeq;
    /** 稳定错误码。 */
    private String code;
    /** 差异级别：INFO / WARN / CRITICAL。 */
    private String severity;
    /** 人类可读说明。 */
    private String message;
    /** 期望值。 */
    private String expected;
    /** 观测值。 */
    private String observed;

    public String getReportId() {
        return reportId;
    }

    public void setReportId(String reportId) {
        this.reportId = reportId;
    }

    public int getIssueSeq() {
        return issueSeq;
    }

    public void setIssueSeq(int issueSeq) {
        this.issueSeq = issueSeq;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getSeverity() {
        return severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getExpected() {
        return expected;
    }

    public void setExpected(String expected) {
        this.expected = expected;
    }

    public String getObserved() {
        return observed;
    }

    public void setObserved(String observed) {
        this.observed = observed;
    }
}
