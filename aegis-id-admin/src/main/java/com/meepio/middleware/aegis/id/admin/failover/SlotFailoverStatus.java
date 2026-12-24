package com.meepio.middleware.aegis.id.admin.failover;

/**
 * 槽故障切换会话状态。
 *
 * <p>状态机不是管理后台的展示字段，而是入口隔离编排的执行顺序约束。
 * 每个状态只能由固定前置状态推进，任何 CAS 失败都必须停止，不允许用
 * “重新提交一次”覆盖已有证据。</p>
 *
 * <p>完整执行流程：</p>
 * <pre>
 * FROZEN
 *   -> ISOLATED              旧 Redis / 代理 / JVM 补段入口已隔离并验证
 *   -> FRONTIER_COLLECTED    DB / 隔离器 / 操作员共同得到安全前沿
 *   -> PROMOTING             已消费审批，准备提升 epoch
 *   -> PROMOTED              DB 权威已进入新 epoch + DB_ONLY
 *
 * FROZEN / ISOLATED / FRONTIER_COLLECTED / PROMOTING -> FAILED
 * FROZEN / ISOLATED / FRONTIER_COLLECTED -> CANCELED
 * </pre>
 */
public enum SlotFailoverStatus {

    /** 槽已经冻结，新的大段授权和小批补段入口停止扩大边界。 */
    FROZEN,

    /** 旧入口隔离动作已执行，并且隔离管理器确认验证通过。 */
    ISOLATED,

    /** 安全前沿已收集；该值只能向前，未确认尾部按永久跳号处理。 */
    FRONTIER_COLLECTED,

    /** 审批已消费，会话正在执行 DB epoch 提升；该状态崩溃后需人工对账。 */
    PROMOTING,

    /** DB 权威已提升到新 epoch 并进入 DB_ONLY，会话终态。 */
    PROMOTED,

    /** 编排过程失败。底层槽状态以 DB 为准，会话保留错误原因供恢复。 */
    FAILED,

    /** 编排在提升前被取消，会话终态；槽可能仍保持 FROZEN。 */
    CANCELED
}
