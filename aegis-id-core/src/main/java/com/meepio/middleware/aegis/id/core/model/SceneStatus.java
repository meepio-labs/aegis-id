package com.meepio.middleware.aegis.id.core.model;

/**
 * 场景生命周期状态。
 *
 * <p>CLOSED 是终态，只允许查询和审计，不允许重新打开后继续发号。</p>
 */
public enum SceneStatus {
    /** 正常接入。 */
    ACTIVE,
    /** 管理动作或故障预案冻结。 */
    FROZEN,
    /** 场景下线终态。 */
    CLOSED
}
