package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 默认日志告警实现。
 *
 * <p>用于本地开发和测试。生产环境应提供自己的
 * {@link ReconciliationAlertListener}，把 CRITICAL / WARN 转换为可值班、
 * 可聚合、可认领的告警事件。</p>
 */
public final class LoggingReconciliationAlertListener
        implements ReconciliationAlertListener {
    private static final Logger LOGGER =
            Logger.getLogger(LoggingReconciliationAlertListener.class.getName());

    @Override
    public void onReport(ReconciliationReport report) {
        if (report.isHealthy()) {
            LOGGER.log(Level.INFO, "Aegis ID reconciliation healthy: scene={0}, slot={1}",
                    new Object[]{report.getSceneId(), report.getSlotId()});
            return;
        }
        for (ReconciliationIssue issue : report.getIssues()) {
            Level level = issue.getSeverity() == ReconciliationSeverity.CRITICAL
                    ? Level.SEVERE : Level.WARNING;
            LOGGER.log(level, "Aegis ID reconciliation issue: scene={0}, slot={1}, "
                            + "code={2}, expected={3}, observed={4}, message={5}",
                    new Object[]{report.getSceneId(), report.getSlotId(),
                            issue.getCode(), issue.getExpected(), issue.getObserved(),
                            issue.getMessage()});
        }
    }

    @Override
    public void onError(String sceneId, int slotId, RuntimeException error) {
        LOGGER.log(Level.SEVERE, "Aegis ID reconciliation failed: scene={0}, slot={1}",
                new Object[]{sceneId, slotId, error});
    }
}
