package com.meepio.middleware.aegis.id.admin.recovery;

/**
 * DB_ONLY 槽恢复编排状态。
 *
 * <p>状态机不是后台页面上的展示字段，而是恢复动作的强制顺序。DB_ONLY
 * 恢复会重新打开 Redis 补段路径，因此必须在执行权威恢复前分别证明：</p>
 * <ol>
 *   <li>新的 Redis bucket 已经可用，且与本次会话声明的 bucket 完全一致；</li>
 *   <li>旧 DB_ONLY 补段入口已经物理隔离，晚到请求会被 routeVersion
 *       fencing 拒绝；</li>
 *   <li>审批单已被一次性消费，然后才允许调用权威恢复原语。</li>
 * </ol>
 *
 * <p>完整执行流程：</p>
 * <pre>
 * CREATED
 *   -> REDIS_READY           新 Redis bucket 探测和身份校验通过
 *   -> OLD_ENTRY_ISOLATED    旧 DB_ONLY 入口隔离并独立验证通过
 *   -> RECOVERING            审批已消费，准备执行权威恢复
 *   -> RECOVERED             resumeSlotFromDbOnly 成功，槽回到 NORMAL
 *
 * CREATED / REDIS_READY / OLD_ENTRY_ISOLATED -> CANCELED
 * CREATED / REDIS_READY / OLD_ENTRY_ISOLATED / RECOVERING -> FAILED
 * </pre>
 */
public enum SlotRecoveryStatus {

    /** 会话已创建，尚未验证新 Redis bucket。 */
    CREATED,

    /** 新 Redis bucket 已通过就绪管理器独立验证。 */
    REDIS_READY,

    /** 旧 DB_ONLY 补段入口已隔离，并且隔离管理器二次验证通过。 */
    OLD_ENTRY_ISOLATED,

    /**
     * 审批已消费，正在执行权威恢复。
     *
     * <p>这是崩溃窗口：进程在这里宕机后不能自动重试，必须保留会话证据
     * 并由人工核对 DB 槽状态和 Redis 路由，再决定重新申请审批。</p>
     */
    RECOVERING,

    /** 权威恢复成功，槽已回到 NORMAL 并发布新 routeVersion。 */
    RECOVERED,

    /** 恢复前取消，终态；槽保持 DB_ONLY。 */
    CANCELED,

    /** 编排失败，终态；底层权威状态以 DB 为准，错误证据保留在会话中。 */
    FAILED
}
