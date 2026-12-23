package com.meepio.middleware.aegis.id.grpc.server;

import io.grpc.Server;
import org.springframework.context.SmartLifecycle;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * gRPC Server 的 Spring 生命周期包装。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>Spring 启动阶段调用 {@link #start()}，绑定端口或 in-process 名称；</li>
 *   <li>服务运行中 {@link #isRunning()} 返回 true；</li>
 *   <li>Spring 优雅停机时调用 {@link #stop()}；</li>
 *   <li>先等待 {@code shutdownGraceMillis}，超时后强制关闭，避免残留连接。</li>
 * </ol>
 */
public final class AegisIdGrpcServerLifecycle implements SmartLifecycle {

    /** gRPC Server 实例。 */
    private final Server server;

    /** 优雅停机等待时间，单位毫秒。 */
    private final long shutdownGraceMillis;

    /** 当前运行状态，volatile 保证多线程可见。 */
    private volatile boolean running;

    public AegisIdGrpcServerLifecycle(Server server, long shutdownGraceMillis) {
        this.server = Objects.requireNonNull(server, "server must not be null");
        if (shutdownGraceMillis <= 0) {
            throw new IllegalArgumentException(
                    "shutdownGraceMillis must be positive");
        }
        this.shutdownGraceMillis = shutdownGraceMillis;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        try {
            server.start();
        } catch (IOException error) {
            throw new IllegalStateException("start aegis grpc server failed",
                    error);
        }
        running = true;
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        try {
            server.shutdown();
            if (!server.awaitTermination(shutdownGraceMillis,
                    TimeUnit.MILLISECONDS)) {
                server.shutdownNow();
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            server.shutdownNow();
        } finally {
            running = false;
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
    public void stop(Runnable callback) {
        try {
            stop();
        } finally {
            callback.run();
        }
    }

    @Override
    public int getPhase() {
        // 比默认 Web 生命周期更早启动，便于端口尽早可用。
        return SmartLifecycle.DEFAULT_PHASE - 100;
    }
}
