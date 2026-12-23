package com.meepio.middleware.aegis.id.drill;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;

/**
 * Redis 拆段层的确定性故障注入代理。
 *
 * <p>它不重写 Lua 语义，只在真实 allocator 的关键阶段插入异常，用于验证
 * JVM 侧的 alloc_id 意图、重试和恢复协议。最适合演练两类窗口：</p>
 * <ul>
 *   <li>请求未达 Redis：目标状态一定没有变化；</li>
 *   <li>Redis 已写入但响应丢失：alloc 记录和 cursor 已推进，调用方不知道。</li>
 * </ul>
 */
public final class FaultInjectionSegmentAllocator implements SegmentAllocator {

    /** 当前注入的故障阶段。 */
    public enum FailurePoint {
        /** allocate 请求未达 Redis。 */
        ALLOCATE_BEFORE_WRITE,
        /** Redis 已经写入 alloc 和 cursor，但响应丢失。 */
        ALLOCATE_AFTER_WRITE,
        /** Redis 已经完成 install，但响应丢失。 */
        INSTALL_AFTER_WRITE
    }

    /** 真实拆段实现；通常包装内存原子存储或 RedisScriptExecutor。 */
    private final SegmentAllocator delegate;

    /** 当前故障点；为空表示不注入。 */
    private FailurePoint failurePoint;

    /** 剩余注入次数。 */
    private int remainingFailures;

    /** 已触发注入次数。 */
    private int triggeredFailures;

    /** allocate 调用次数，包括注入异常的调用。 */
    private int allocateCalls;

    /** install 调用次数，包括注入异常的调用。 */
    private int installCalls;

    public FaultInjectionSegmentAllocator(SegmentAllocator delegate) {
        if (delegate == null) {
            throw new AegisIdException("delegate allocator must not be null");
        }
        this.delegate = delegate;
    }

    /** 注入一次 allocate 响应丢失：Redis 已拆段，JVM 只能看到异常。 */
    public synchronized void failOnAllocateResponseOnce() {
        this.failurePoint = FailurePoint.ALLOCATE_AFTER_WRITE;
        this.remainingFailures = 1;
    }

    /** 注入一次 allocate 请求未达 Redis：Redis 状态不变化。 */
    public synchronized void failBeforeAllocateOnce() {
        this.failurePoint = FailurePoint.ALLOCATE_BEFORE_WRITE;
        this.remainingFailures = 1;
    }

    /** 注入一次 install 响应丢失：Redis 已安装，调用方只看到异常。 */
    public synchronized void failOnInstallResponseOnce() {
        this.failurePoint = FailurePoint.INSTALL_AFTER_WRITE;
        this.remainingFailures = 1;
    }

    public synchronized int getTriggeredFailures() {
        return triggeredFailures;
    }

    public synchronized int getAllocateCalls() {
        return allocateCalls;
    }

    public synchronized int getInstallCalls() {
        return installCalls;
    }

    @Override
    public Segment install(InstallSegmentCommand command) {
        synchronized (this) {
            installCalls++;
        }
        // 第 1 步：真实 Redis 安装。成功返回后，状态已经写入目标存储。
        Segment segment = delegate.install(command);
        // 第 2 步：响应丢失窗口。上层不能把这次结果当成失败后换 rangeId。
        if (shouldFail(FailurePoint.INSTALL_AFTER_WRITE)) {
            throw new AegisIdException("injected redis install response loss");
        }
        return segment;
    }

    @Override
    public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                            String allocId, int size, String requestFingerprint) {
        synchronized (this) {
            allocateCalls++;
        }
        // 第 1 步：请求未达 Redis。此时 allocId 尚未写入，重试同一 allocId
        // 是安全的；但仍不允许直接生成新 allocId，否则并发窗口无法解释。
        if (shouldFail(FailurePoint.ALLOCATE_BEFORE_WRITE)) {
            throw new AegisIdException("injected redis allocate request loss");
        }

        // 第 2 步：真实 Redis 原子拆段。这里包含身份校验、allocId 幂等、
        // 授权边界校验和 cursor 推进。
        Segment segment = delegate.allocate(sceneId, slotId, epoch, rangeId,
                allocId, size, requestFingerprint);

        // 第 3 步：写成功但响应丢失。JVM 必须保留 UNCERTAIN allocId，
        // 后续只能查询或用同一 allocId 重试。
        if (shouldFail(FailurePoint.ALLOCATE_AFTER_WRITE)) {
            throw new AegisIdException("injected redis allocate response loss");
        }
        return segment;
    }

    @Override
    public Segment getAllocation(String sceneId, int slotId, String allocId) {
        return delegate.getAllocation(sceneId, slotId, allocId);
    }

    @Override
    public SegmentState getState(String sceneId, int slotId) {
        return delegate.getState(sceneId, slotId);
    }

    /** 消费一次注入，保证一次配置只影响一个明确窗口。 */
    private synchronized boolean shouldFail(FailurePoint expected) {
        if (failurePoint != expected || remainingFailures <= 0) {
            return false;
        }
        remainingFailures--;
        triggeredFailures++;
        return true;
    }
}
