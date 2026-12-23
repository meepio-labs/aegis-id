package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationMetrics;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.concurrent.TimeUnit;

/**
 * Micrometer 版对账指标适配器。
 *
 * <p>输出指标：</p>
 * <ul>
 *   <li>{@code aegis.id.reconciliation.result}：result=healthy/warn/critical/error</li>
 *   <li>{@code aegis.id.reconciliation.issues}：severity=INFO/WARN/CRITICAL</li>
 *   <li>{@code aegis.id.reconciliation.duration}：对账耗时</li>
 * </ul>
 *
 * <p>“critical” 表示对账执行成功但发现 CRITICAL 差异；“error” 表示 DB 或
 * Redis 读取失败，没有可信报告。两者必须分开统计，不能都归为失败。</p>
 */
public final class MicrometerReconciliationMetrics implements ReconciliationMetrics {
    /** Micrometer 注册表。 */
    private final MeterRegistry meterRegistry;
    /** 对账耗时。 */
    private final Timer durationTimer;
    /** 无差异对账计数。 */
    private final Counter healthyCounter;
    /** 有 WARN 差异但对账执行成功的计数。 */
    private final Counter warnCounter;
    /** 有 CRITICAL 差异但对账执行成功的计数。 */
    private final Counter criticalCounter;
    /** 对账执行失败计数。 */
    private final Counter errorCounter;
    /** INFO 差异数量。 */
    private final Counter infoIssueCounter;
    /** WARN 差异数量。 */
    private final Counter warnIssueCounter;
    /** CRITICAL 差异数量。 */
    private final Counter criticalIssueCounter;

    public MicrometerReconciliationMetrics(MeterRegistry meterRegistry) {
        if (meterRegistry == null) {
            throw new IllegalArgumentException("meterRegistry must not be null");
        }
        this.meterRegistry = meterRegistry;
        this.durationTimer = Timer.builder("aegis.id.reconciliation.duration")
                .description("Aegis ID reconciliation latency")
                .register(meterRegistry);
        this.healthyCounter = resultCounter("healthy");
        this.warnCounter = resultCounter("warn");
        this.criticalCounter = resultCounter("critical");
        this.errorCounter = resultCounter("error");
        this.infoIssueCounter = issueCounter(ReconciliationSeverity.INFO);
        this.warnIssueCounter = issueCounter(ReconciliationSeverity.WARN);
        this.criticalIssueCounter = issueCounter(ReconciliationSeverity.CRITICAL);
    }

    @Override
    public void success(ReconciliationReport report, long durationMillis) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        if (report.hasCritical()) {
            criticalCounter.increment();
        } else if (!report.isHealthy()) {
            warnCounter.increment();
        } else {
            healthyCounter.increment();
        }
        for (ReconciliationIssue issue : report.getIssues()) {
            issueCounter(issue.getSeverity()).increment();
        }
        durationTimer.record(durationMillis, TimeUnit.MILLISECONDS);
    }

    @Override
    public void failure(String sceneId, int slotId, RuntimeException error,
            long durationMillis) {
        errorCounter.increment();
        durationTimer.record(durationMillis, TimeUnit.MILLISECONDS);
    }

    private Counter resultCounter(String result) {
        return Counter.builder("aegis.id.reconciliation.result")
                .tag("result", result)
                .description("Aegis ID reconciliation results")
                .register(meterRegistry);
    }

    private Counter issueCounter(ReconciliationSeverity severity) {
        return Counter.builder("aegis.id.reconciliation.issues")
                .tag("severity", severity.name())
                .description("Aegis ID reconciliation issues")
                .register(meterRegistry);
    }
}
