package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 对账告警监听器。
 *
 * <p>实现应保证非阻塞和异常隔离：监听器失败不能影响对账循环；
 * 生产接入方应把它桥接到内部告警平台、Prometheus Alertmanager 或工单系统。</p>
 */
public interface ReconciliationAlertListener {

    void onReport(ReconciliationReport report);

    /**
     * 对账执行失败时调用。
     *
     * <p> scheduled 任务不能因为一次 DB / Redis 异常被永久取消，因此调用方
     * 必须捕获异常并通知监听器；监听器再决定是否升级基础设施告警。</p>
     */
    void onError(String sceneId, int slotId, RuntimeException error);
}
