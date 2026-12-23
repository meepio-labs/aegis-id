package com.meepio.middleware.aegis.id.core.model;

/**
 * 小批领取观测状态。
 *
 * <p>观测状态只描述平台是否确认这次领取，不描述 JVM 内部消费位置。
 * JVM 崩溃后无法证明本地已发到哪里，因此恢复出的旧批次不能重新进入缓冲。</p>
 */
public enum AllocStatus {
    /** Redis 已确认拆出该小批。 */
    OBSERVED,
    /** 该小批已关闭；未用尾部按永久跳号处理。 */
    CLOSED,
    /** 无法确认超时请求是否成功，等待恢复或人工审计。 */
    UNCERTAIN
}
