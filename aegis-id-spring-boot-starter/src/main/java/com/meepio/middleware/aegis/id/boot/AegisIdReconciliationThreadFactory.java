package com.meepio.middleware.aegis.id.boot;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 定时对账线程工厂。
 *
 * <p>使用 daemon 线程，避免测试进程或异常关闭路径因为一个后台对账线程
 * 无法退出。线程名带序号，便于日志、线程 dump 和容器排障定位。</p>
 */
final class AegisIdReconciliationThreadFactory implements ThreadFactory {
    private final AtomicLong sequence = new AtomicLong();

    @Override
    public Thread newThread(Runnable runnable) {
        Thread thread = new Thread(runnable,
                "aegis-id-reconciliation-" + sequence.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    }
}
