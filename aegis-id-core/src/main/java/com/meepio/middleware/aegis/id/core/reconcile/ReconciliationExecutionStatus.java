package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 对账执行状态。
 *
 * <p>该状态只描述“本次对账任务是否执行成功”，不描述槽本身是否健康。
 * 例如一次对账成功执行，但发现 CRITICAL 差异时，状态仍然是 SUCCESS，
 * 业务健康状态由 {@link ReconciliationExecutionRecord#isHealthy()} 表达。</p>
 */
public enum ReconciliationExecutionStatus {
    /** 对账器完成读取与比较，并生成结构化报告。 */
    SUCCESS,

    /** 对账器读取 DB / Redis 或执行比较时失败，没有可信报告。 */
    FAILED
}
