package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 基于固定延迟的定时对账服务。
 *
 * <p>该类只负责调度，不拥有线程池生命周期；调用方传入的
 * {@link ScheduledExecutorService} 应由 Spring 容器或平台服务关闭。
 * start / stop 是幂等的，可用于应用生命周期回调。</p>
 */
public final class ScheduledReconciliationService {
    private final ReconciliationJob job;
    private final ScheduledExecutorService executor;
    private final long initialDelayMillis;
    private final long periodMillis;
    private ScheduledFuture<?> future;
    private boolean started;

    public ScheduledReconciliationService(ReconciliationJob job,
                                          ScheduledExecutorService executor,
                                          long initialDelayMillis,
                                          long periodMillis) {
        if (job == null) {
            throw new IllegalArgumentException("job must not be null");
        }
        if (executor == null) {
            throw new IllegalArgumentException("executor must not be null");
        }
        if (initialDelayMillis < 0) {
            throw new IllegalArgumentException("initialDelayMillis must not be negative");
        }
        if (periodMillis <= 0) {
            throw new IllegalArgumentException("periodMillis must be positive");
        }
        this.job = job;
        this.executor = executor;
        this.initialDelayMillis = initialDelayMillis;
        this.periodMillis = periodMillis;
    }

    /** 启动定时任务；重复调用不会创建第二个调度。 */
    public synchronized void start() {
        if (started) {
            return;
        }
        future = executor.scheduleWithFixedDelay(job, initialDelayMillis,
                periodMillis, TimeUnit.MILLISECONDS);
        started = true;
    }

    /** 停止调度；不会 shutdown 调用方拥有的线程池。 */
    public synchronized void stop() {
        if (future != null) {
            future.cancel(false);
            future = null;
        }
        started = false;
    }

    public synchronized boolean isStarted() {
        return started;
    }
}
