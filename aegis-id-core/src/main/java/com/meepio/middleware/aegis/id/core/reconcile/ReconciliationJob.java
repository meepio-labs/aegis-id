package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 可被定时框架调用的对账任务。
 *
 * <p>该任务逐个对账注册的 scene + slot，并把报告或执行异常交给告警监听器。
 * 它不直接修改任何状态，也不做自动恢复，保证控制面动作仍需显式审批。</p>
 */
public final class ReconciliationJob implements Runnable {
    private final SegmentReconciler reconciler;
    private final ReconciliationAlertListener listener;
    private final List<ReconciliationTarget> targets;
    private final ReconciliationReportStore reportStore;
    private final ReconciliationMetrics metrics;

    public ReconciliationJob(SegmentReconciler reconciler,
                             ReconciliationAlertListener listener,
                             List<ReconciliationTarget> targets) {
        this(reconciler, listener, targets, null,
                NoOpReconciliationMetrics.INSTANCE);
    }

    /**
     * 创建带观测能力的对账任务。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>逐个目标记录开始时间；</li>
     *   <li>调用只读对账器；</li>
     *   <li>通知监听器并输出指标；</li>
     *   <li>写入对账执行记录；</li>
     *   <li>异常时同样记录失败，不中断后续目标。</li>
     * </ol>
     *
     * @param reconciler 对账器
     * @param listener 告警监听器
     * @param targets 对账目标
     * @param reportStore 对账记录存储；null 表示不保存
     * @param metrics 指标回调；null 使用空实现
     */
    public ReconciliationJob(SegmentReconciler reconciler,
            ReconciliationAlertListener listener,
            List<ReconciliationTarget> targets,
            ReconciliationReportStore reportStore,
            ReconciliationMetrics metrics) {
        if (listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        this.reconciler = reconciler;
        this.listener = listener;
        this.targets = Collections.unmodifiableList(
                new ArrayList<ReconciliationTarget>(targets));
        this.reportStore = reportStore;
        this.metrics = metrics == null
                ? NoOpReconciliationMetrics.INSTANCE : metrics;
    }

    @Override
    public void run() {
        for (ReconciliationTarget target : targets) {
            long startedAtMillis = System.currentTimeMillis();
            try {
                // Step 1：执行只读对账，生成结构化报告。
                ReconciliationReport report = reconciler.reconcile(
                        target.getSceneId(), target.getSlotId());
                long finishedAtMillis = System.currentTimeMillis();
                // Step 2：无论健康与否都交给监听器，便于外部告警。
                listener.onReport(report);
                // Step 3：输出结果、差异级别和耗时指标。
                metrics.success(report, finishedAtMillis - startedAtMillis);
                // Step 4：保存执行记录，供管理后台查询和审计。
                recordSuccess(UUID.randomUUID().toString(), report,
                        startedAtMillis, finishedAtMillis);
            } catch (RuntimeException e) {
                // Step 5：异常必须被捕获。ScheduledExecutorService 的周期任务
                // 一旦抛出未处理异常，后续执行会被静默取消。
                listener.onError(target.getSceneId(), target.getSlotId(), e);
                long finishedAtMillis = System.currentTimeMillis();
                metrics.failure(target.getSceneId(), target.getSlotId(), e,
                        finishedAtMillis - startedAtMillis);
                recordFailure(UUID.randomUUID().toString(), target,
                        startedAtMillis, finishedAtMillis, e);
            }
        }
    }

    private void recordSuccess(String reportId, ReconciliationReport report,
            long startedAtMillis, long finishedAtMillis) {
        if (reportStore != null) {
            reportStore.record(ReconciliationExecutionRecord.success(
                    reportId, report, startedAtMillis, finishedAtMillis));
        }
    }

    private void recordFailure(String reportId, ReconciliationTarget target,
            long startedAtMillis, long finishedAtMillis, RuntimeException error) {
        if (reportStore != null) {
            reportStore.record(ReconciliationExecutionRecord.failure(
                    reportId, target.getSceneId(), target.getSlotId(),
                    startedAtMillis, finishedAtMillis,
                    error == null ? null : error.getMessage()));
        }
    }
}
