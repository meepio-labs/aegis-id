package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 一条结构化对账差异。
 *
 * <p>平台不应只依赖日志字符串告警。每条 issue 都带稳定 code、severity、
 * 期望值和观测值，便于管理后台展示、告警系统去重和故障复盘。</p>
 */
public final class ReconciliationIssue {
    /** 稳定错误码，例如 REDIS_EPOCH_ROLLBACK。 */
    private final String code;
    /** 问题级别，决定告警和应急动作。 */
    private final ReconciliationSeverity severity;
    /** 人类可读说明，用于值班初判。 */
    private final String message;
    /** DB 或协议推导出的期望值。 */
    private final String expected;
    /** Redis / 观测数据中的实际值。 */
    private final String observed;

    public ReconciliationIssue(String code, ReconciliationSeverity severity,
                               String message, String expected, String observed) {
        this.code = code;
        this.severity = severity;
        this.message = message;
        this.expected = expected;
        this.observed = observed;
    }

    public String getCode() {
        return code;
    }

    public ReconciliationSeverity getSeverity() {
        return severity;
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
