package com.meepio.middleware.aegis.id.core.model;

/**
 * 严格连号独立序列状态。
 *
 * <p>该状态只描述 id_strict_sequence 的序列行，不替代场景状态。
 * 正常情况下两者同步关闭；如果看到不一致，应停止操作并进入审计，
 * 不允许管理后台自动“修复”状态。</p>
 */
public enum StrictSequenceStatus {
    /** 可在业务事务内串行领取编号。 */
    ACTIVE,
    /** 终态：场景或序列已关闭，禁止继续发号。 */
    CLOSED
}
