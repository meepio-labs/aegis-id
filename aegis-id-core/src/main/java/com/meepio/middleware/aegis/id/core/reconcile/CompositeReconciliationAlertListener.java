package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 组合式对账告警监听器。
 *
 * <p>Aegis ID 的对账结果可能同时被多个系统消费：日志监听器、公司告警平台、
 * Micrometer 指标适配器，以及管理模块的自动止血动作。Spring Boot 装配层会把
 * 容器中的所有 {@link ReconciliationAlertListener} 汇总到本类，再交给
 * {@link ReconciliationJob}，避免出现“只有一个监听器能生效”的隐式限制。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>按构造时的顺序调用每个子监听器；</li>
 *   <li>某个子监听器抛出 RuntimeException 时先记录为第一个失败，不让异常中断
 *       后续监听器；</li>
 *   <li>所有子监听器都被调用后，如果存在失败则重新抛出第一个异常；</li>
 *   <li>子监听器抛出的 Error 不吞掉，直接交给 JVM / 线程池处理。</li>
 * </ol>
 *
 * <p>这个隔离策略服务于平台安全目标：告警系统故障不能阻止自动冻结监听器执行，
 * 自动冻结监听器故障也不能阻止公司告警平台收到 CRITICAL 通知。对账任务本身
 * 仍会捕获监听器抛出的聚合异常，并把它记录为一次对账执行失败。</p>
 */
public final class CompositeReconciliationAlertListener
        implements ReconciliationAlertListener {

    /** 按 Spring Order 或 Bean 注册顺序排列的子监听器。 */
    private final List<ReconciliationAlertListener> listeners;

    /**
     * 创建组合监听器。
     *
     * @param listeners 子监听器集合；允许为空，但为空时不会产生任何告警或动作
     */
    public CompositeReconciliationAlertListener(
            Collection<? extends ReconciliationAlertListener> listeners) {
        if (listeners == null) {
            throw new IllegalArgumentException("listeners must not be null");
        }
        List<ReconciliationAlertListener> copy =
                new ArrayList<ReconciliationAlertListener>();
        for (ReconciliationAlertListener listener : listeners) {
            if (listener == null) {
                throw new IllegalArgumentException(
                        "reconciliation listener must not be null");
            }
            copy.add(listener);
        }
        this.listeners = Collections.unmodifiableList(copy);
    }

    @Override
    public void onReport(ReconciliationReport report) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        RuntimeException firstFailure = null;
        for (ReconciliationAlertListener listener : listeners) {
            try {
                // 每个子监听器都独立消费同一份不可变报告。
                listener.onReport(report);
            } catch (RuntimeException ex) {
                if (firstFailure == null) {
                    firstFailure = ex;
                }
            }
        }
        rethrowIfFailed(firstFailure);
    }

    @Override
    public void onError(String sceneId, int slotId, RuntimeException error) {
        RuntimeException firstFailure = null;
        for (ReconciliationAlertListener listener : listeners) {
            try {
                // 基础设施异常同样广播给所有监听器；是否升级告警由实现决定。
                listener.onError(sceneId, slotId, error);
            } catch (RuntimeException ex) {
                if (firstFailure == null) {
                    firstFailure = ex;
                }
            }
        }
        rethrowIfFailed(firstFailure);
    }

    /** 返回只读子监听器列表，供自动装配测试和诊断工具检查实际消费方。 */
    public List<ReconciliationAlertListener> getListeners() {
        return listeners;
    }

    /**
     * 所有子监听器执行完毕后再抛出第一个失败。
     *
     * <p>不合并异常消息，是为了保留原始异常类型和堆栈；调用方仍然可以通过
     * {@code addSuppressed} 在实现层补充后续失败。这里保持简单，避免核心模块
     * 依赖特定日志框架。</p>
     */
    private void rethrowIfFailed(RuntimeException failure) {
        if (failure != null) {
            throw failure;
        }
    }
}
