package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 对账问题严重级别。
 *
 * <p>对账只发现问题，不自动修改 DB 或 Redis 状态。CRITICAL 表示可能存在
 * 回退、重叠或协议破坏，应立即冻结相关槽并进入故障流程。</p>
 */
public enum ReconciliationSeverity {
    /** 信息：状态符合预期，例如授权尚未安装。 */
    INFO,
    /** 警告：存在不确定状态，需要恢复或人工确认。 */
    WARN,
    /** 严重：怀疑状态回退、区间重叠或幂等协议被破坏。 */
    CRITICAL
}
