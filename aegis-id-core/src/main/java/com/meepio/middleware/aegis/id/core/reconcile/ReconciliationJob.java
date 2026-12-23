package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

    public ReconciliationJob(SegmentReconciler reconciler,
                             ReconciliationAlertListener listener,
                             List<ReconciliationTarget> targets) {
        if (listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        this.reconciler = reconciler;
        this.listener = listener;
        this.targets = Collections.unmodifiableList(
                new ArrayList<ReconciliationTarget>(targets));
    }

    @Override
    public void run() {
        for (ReconciliationTarget target : targets) {
            try {
                // Step 1：执行只读对账，生成结构化报告。
                ReconciliationReport report = reconciler.reconcile(
                        target.getSceneId(), target.getSlotId());
                // Step 2：无论健康与否都交给监听器，便于记录成功率和快照。
                listener.onReport(report);
            } catch (RuntimeException e) {
                // Step 3：异常必须被捕获。ScheduledExecutorService 的周期任务
                // 一旦抛出未处理异常，后续执行会被静默取消。
                listener.onError(target.getSceneId(), target.getSlotId(), e);
            }
        }
    }
}
