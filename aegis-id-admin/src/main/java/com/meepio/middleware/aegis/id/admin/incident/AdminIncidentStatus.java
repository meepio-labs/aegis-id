package com.meepio.middleware.aegis.id.admin.incident;

/**
 * 管理事件的生命周期状态。
 *
 * <p>事件状态只描述响应过程，不代表槽状态已经恢复。例如事件进入
 * {@code PROCESSING} 只说明值班已经接手；槽是否可以恢复仍必须读取 DB
 * 权威状态并走对应审批。当前实现提供最小闭环：</p>
 *
 * <pre>
 * OPEN → PROCESSING → CLOSED
 *   └────────────────→ CLOSED
 * </pre>
 *
 * <p>产品设计中的 {@code MITIGATED} 需要自动关联冻结、epoch 提升和入口隔离
 * 等多个控制面动作，当前先不把它暴露为可写状态，避免 UI 展示“已缓解”
 * 但底层 fencing 尚未确认。</p>
 */
public enum AdminIncidentStatus {

    /** 新发现的 P0/P1 事件，尚未有人接手。 */
    OPEN,

    /** 值班或平台负责人已经确认并开始处理。 */
    PROCESSING,

    /** 事件已关闭；关闭动作本身会写入管理审计。 */
    CLOSED
}
