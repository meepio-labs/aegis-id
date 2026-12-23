package com.meepio.middleware.aegis.id.core.intent;

/**
 * alloc_id 发起方意图状态。
 *
 * <p>状态只由 JVM 本地持久化，不写入 Redis。Redis 只有“是否存在该 alloc_id”
 * 的幂等事实；本地状态用于决定重启后是否需要恢复。</p>
 */
public enum AllocationIntentStatus {
    /** 意图已落盘，尚未获得 Redis 确认。 */
    REQUESTED,

    /** 已确认 Redis 返回或已拆出小批；不等于小批已全部发完。 */
    ALLOCATED,

    /** 调用异常后无法判断是否成功，只能用原 alloc_id 查询或重试。 */
    UNCERTAIN
}
