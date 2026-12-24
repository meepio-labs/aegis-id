package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 生产观测监控任务。
 *
 * <p>每轮执行的顺序是固定的：</p>
 * <ol>
 *   <li>生成当前观测报表；</li>
 *   <li>把 Summary 固化为快照，供趋势分析；</li>
 *   <li>评估阈值并创建 / 复用管理事件。</li>
 * </ol>
 *
 * <p>任务失败不会自动执行任何恢复动作。下一轮会重新读取权威观测数据；
 * 长期失败应通过进程存活和事件缺失监控发现。</p>
 */
public final class ObservationMonitorJob implements Runnable {

    /** 观测报表服务。 */
    private final ObservationReportService reportService;

    /** 快照服务。 */
    private final ObservationSnapshotService snapshotService;

    /** 告警评估服务。 */
    private final ObservationAlertService alertService;

    /** 管理后台配置。 */
    private final AdminConsoleProperties properties;

    /** 防止重复 start 创建多个调度线程。 */
    private final AtomicBoolean started = new AtomicBoolean(false);

    /** 单线程调度器；观测监控不需要并发执行。 */
    private volatile ScheduledExecutorService scheduler;

    public ObservationMonitorJob(ObservationReportService reportService,
                                 ObservationSnapshotService snapshotService,
                                 ObservationAlertService alertService,
                                 AdminConsoleProperties properties) {
        if (reportService == null) {
            throw new IllegalArgumentException("reportService must not be null");
        }
        if (snapshotService == null) {
            throw new IllegalArgumentException("snapshotService must not be null");
        }
        if (alertService == null) {
            throw new IllegalArgumentException("alertService must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        this.reportService = reportService;
        this.snapshotService = snapshotService;
        this.alertService = alertService;
        this.properties = properties;
    }

    /** 启动周期监控；使用 fixed delay 避免慢查询时任务堆积。 */
    public synchronized void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        long interval = properties.getObservation().getMonitorIntervalMillis();
        scheduler = Executors.newSingleThreadScheduledExecutor(
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable,
                                "aegis-observation-monitor");
                        thread.setDaemon(true);
                        return thread;
                    }
                });
        scheduler.scheduleWithFixedDelay(this, interval, interval,
                TimeUnit.MILLISECONDS);
    }

    /** 停止调度；可重复调用，供 Spring destroy method 使用。 */
    public synchronized void stop() {
        ScheduledExecutorService current = scheduler;
        if (current != null) {
            current.shutdownNow();
            scheduler = null;
        }
        started.set(false);
    }

    /** 调度入口；捕获所有异常，保证下一轮仍会执行。 */
    @Override
    public void run() {
        try {
            runOnce();
        } catch (Throwable ex) {
            // 保持与留存清理任务一致的策略：单轮失败不终止调度。
        }
    }

    /**
     * 执行一次快照和告警评估。
     *
     * <p>先快照再评估是有意的：即使告警写入失败，本轮观测值也已进入
     * 趋势历史，后续复盘不会丢失该时间点的指标。</p>
     */
    public List<AdminIncidentRecord> runOnce() {
        long nowMillis = System.currentTimeMillis();
        ObservationReport report = reportService.report(
                new ObservationReportQuery(null,
                        properties.getObservation().getHistoryLimit()),
                nowMillis);
        snapshotService.record(report);
        return alertService.evaluate(report, nowMillis);
    }
}
