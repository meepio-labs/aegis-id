package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 空实现指标回调。
 *
 * <p>当宿主没有接入任何指标系统时，对账任务仍可运行；该实现保证核心
 * 流程不因缺少指标组件而失败。</p>
 */
public enum NoOpReconciliationMetrics implements ReconciliationMetrics {
    /** 单例空实现。 */
    INSTANCE;

    @Override
    public void success(ReconciliationReport report, long durationMillis) {
        // 有意保持空实现。
    }

    @Override
    public void failure(String sceneId, int slotId, RuntimeException error,
            long durationMillis) {
        // 有意保持空实现。
    }
}
