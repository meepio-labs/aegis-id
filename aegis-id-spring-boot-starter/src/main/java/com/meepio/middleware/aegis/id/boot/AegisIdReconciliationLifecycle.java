package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.reconcile.ScheduledReconciliationService;
import org.springframework.context.SmartLifecycle;

/**
 * Spring 生命周期适配器，负责定时对账的优雅启动和停止。
 *
 * <p>启动流程：Spring 容器刷新完成后调用 start，开始固定延迟调度。
 * 停止流程：容器关闭时先调用 stop，取消后续任务；线程池由 Spring bean
 * 的 destroyMethod 统一关闭，避免每个生命周期对象自行管理线程。</p>
 */
public final class AegisIdReconciliationLifecycle implements SmartLifecycle {
    private final ScheduledReconciliationService reconciliationService;
    private volatile boolean running;

    public AegisIdReconciliationLifecycle(
            ScheduledReconciliationService reconciliationService) {
        if (reconciliationService == null) {
            throw new IllegalArgumentException("reconciliationService must not be null");
        }
        this.reconciliationService = reconciliationService;
    }

    @Override
    public void start() {
        reconciliationService.start();
        running = true;
    }

    @Override
    public void stop() {
        reconciliationService.stop();
        running = false;
    }

    @Override
    public void stop(Runnable callback) {
        try {
            stop();
        } finally {
            callback.run();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public boolean isAutoStartup() {
        return true;
    }

    @Override
    public int getPhase() {
        // 使用默认阶段，让依赖注入先完成，再开始周期性读取 DB / Redis。
        return DEFAULT_PHASE;
    }
}
