package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.core.AegisIdException;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 报表导出任务留存清理任务。
 *
 * <p>清理规则：</p>
 * <ul>
 *   <li>只删除创建时间早于 cutoff 的 SUCCESS / FAILED 终态任务；</li>
 *   <li>PENDING / RUNNING 永不由清理线程删除，防止丢失待执行或状态
 *       不确定的任务；</li>
 *   <li>单次清理失败只记录为异常并等待下一轮，不停止调度线程。</li>
 * </ul>
 */
public final class ReportExportRetentionJob implements Runnable {

    /** 导出任务存储。 */
    private final ReportExportStore store;

    /** 终态任务保留期，单位毫秒。 */
    private final long retentionMillis;

    /** 清理调度周期，单位毫秒。 */
    private final long cleanupIntervalMillis;

    /** 防止 start 被重复调用时创建多个调度线程。 */
    private final AtomicBoolean started = new AtomicBoolean(false);

    /** 清理调度器；单线程足够，避免多个节点内并发删除造成噪音。 */
    private volatile ScheduledExecutorService scheduler;

    public ReportExportRetentionJob(ReportExportStore store,
                                    long retentionMillis,
                                    long cleanupIntervalMillis) {
        if (store == null) {
            throw new IllegalArgumentException("store must not be null");
        }
        if (retentionMillis <= 0L) {
            throw new IllegalArgumentException(
                    "retentionMillis must be positive");
        }
        if (cleanupIntervalMillis <= 0L) {
            throw new IllegalArgumentException(
                    "cleanupIntervalMillis must be positive");
        }
        this.store = store;
        this.retentionMillis = retentionMillis;
        this.cleanupIntervalMillis = cleanupIntervalMillis;
    }

    /**
     * 启动周期清理。
     *
     * <p>使用 scheduleWithFixedDelay，上一轮清理结束后再等待 interval，
     * 避免存储短暂变慢时清理请求堆积。守护线程不阻止 JVM 退出，应用
     * 正常关闭时由 stop 显式取消。</p>
     */
    public synchronized void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable,
                                "aegis-report-export-retention");
                        thread.setDaemon(true);
                        return thread;
                    }
                });
        scheduler.scheduleWithFixedDelay(this, cleanupIntervalMillis,
                cleanupIntervalMillis, TimeUnit.MILLISECONDS);
    }

    /** 停止调度；可重复调用，供 Spring Bean destroy method 使用。 */
    public synchronized void stop() {
        ScheduledExecutorService current = scheduler;
        if (current != null) {
            current.shutdownNow();
            scheduler = null;
        }
        started.set(false);
    }

    /**
     * 调度入口。
     *
     * <p>ScheduledExecutorService 的周期任务一旦抛出异常就会停止后续
     * 调度，因此这里必须捕获所有 Throwable。真正的清理动作在
     * {@link #runOnce()} 中执行并返回删除数量。</p>
     */
    @Override
    public void run() {
        try {
            runOnce();
        } catch (Throwable ex) {
            // 留存清理失败不应导致应用不可用；下一轮继续尝试。
            // 生产环境可在外部通过存储错误率和日志告警发现长期失败。
        }
    }

    /**
     * 执行一次清理。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>以当前时间减去 retentionMillis 计算 cutoff；</li>
     *   <li>调用存储删除终态旧任务；</li>
     *   <li>返回删除条数，便于测试和后续接入清理指标。</li>
     * </ol>
     */
    public int runOnce() {
        long now = System.currentTimeMillis();
        long cutoff = now - retentionMillis;
        if (cutoff < 0L) {
            throw new AegisIdException(
                    "retention cutoff overflow: now=" + now
                            + ", retentionMillis=" + retentionMillis);
        }
        return store.deleteTerminalOlderThan(cutoff);
    }
}
