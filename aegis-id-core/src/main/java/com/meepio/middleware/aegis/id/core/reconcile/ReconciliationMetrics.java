package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 对账指标回调。
 *
 * <p>核心模块不依赖 Micrometer。通过该接口可以把对账成功、失败、差异级别
 * 和耗时输出到不同指标系统，同时保持 core 的 Java 8 零依赖约束。</p>
 */
public interface ReconciliationMetrics {
    /**
     * 记录一次成功对账。
     *
     * @param report 对账报告
     * @param durationMillis 耗时
     */
    void success(ReconciliationReport report, long durationMillis);

    /**
     * 记录一次执行失败。
     *
     * @param sceneId 场景 ID
     * @param slotId 槽 ID
     * @param error 异常
     * @param durationMillis 耗时
     */
    void failure(String sceneId, int slotId, RuntimeException error,
            long durationMillis);
}
