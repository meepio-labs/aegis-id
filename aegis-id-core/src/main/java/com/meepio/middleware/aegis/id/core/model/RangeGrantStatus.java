package com.meepio.middleware.aegis.id.core.model;

/**
 * 大区间授权状态机。
 *
 * <p>状态迁移必须由 DB 权威层条件更新完成。Redis 或 JVM 只能携带观测，
 * 不能自行把 GRANTED 改成 CLOSED，也不能让 ABANDONED 回到可分配状态。</p>
 */
public enum RangeGrantStatus {
    /** 请求意图已持久化，等待授权事务结果。 */
    REQUESTED,
    /** DB 已持久化并推进权威边界。 */
    GRANTED,
    /** Redis 已按完整身份安装。 */
    INSTALLED,
    /** Redis 或 JVM 已开始消费。 */
    CONSUMING,
    /** 区间生命周期结束；未用部分永久跳过。 */
    CLOSED,
    /** 人工或恢复流程明确废弃。 */
    ABANDONED,
    /** 请求结果不确定，等待恢复或审计。 */
    UNCERTAIN
}
