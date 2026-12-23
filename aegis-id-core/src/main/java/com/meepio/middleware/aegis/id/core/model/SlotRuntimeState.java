package com.meepio.middleware.aegis.id.core.model;

/**
 * 槽运行状态，用于故障处理和准入控制。
 *
 * <p>SUSPECT / DB_ONLY / FROZEN 必须由控制面或明确的恢复流程设置；
 * Redis 回退、旧入口未隔离或无法确认前沿时，不能自动把状态改回 NORMAL。</p>
 */
public enum SlotRuntimeState {
    /** 正常：DB 授权，Redis 拆段，JVM 消费。 */
    NORMAL,
    /** 怀疑状态回退或状态不确定，暂停补段并等待审计。 */
    SUSPECT,
    /** 受控 DB 兜底路径，只有新代次允许参与。 */
    DB_ONLY,
    /** 停止授权和补段；恢复需控制面确认。 */
    FROZEN
}
