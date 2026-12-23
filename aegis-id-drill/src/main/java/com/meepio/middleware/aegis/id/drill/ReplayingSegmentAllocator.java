package com.meepio.middleware.aegis.id.drill;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.segment.AtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;

import java.util.ArrayList;
import java.util.List;

/**
 * 可回放、可回退的 Redis 拆段演练器。
 *
 * <p>它记录每次成功写入 install / allocate 的完整参数，并把当前内存存储
 * 当作“旧 Redis 主”。调用 {@link #rollbackLastAllocation()} 时，会删除最后一次
 * allocate 写入，再用之前已确认的操作重建一个新存储，模拟：</p>
 * <pre>
 * 旧主：已经把 cursor 从 0 推进到 4，并保存 allocId=A
 * 从库：尚未复制这次写入
 * 新主：cursor 仍是 0，getAllocation(A) 返回 null
 * </pre>
 *
 * <p>回退后，平台不能直接“刷新重新领号”。正确动作是先对账发现 OBSERVED
 * alloc 缺失，再冻结槽并提升 epoch；本演练器用于把这个边界固化成测试。</p>
 */
public final class ReplayingSegmentAllocator implements SegmentAllocator {

    /** 保护写入日志和当前存储，保证演练操作顺序确定。 */
    private final Object lock = new Object();

    /** 当前逻辑 Redis 状态；rollback 后会被重建。 */
    private AtomicSegmentStore store = new InMemoryAtomicSegmentStore();

    /** 已成功写入的操作日志；仅用于演练回放，不是生产持久化机制。 */
    private final List<AppliedOperation> operations = new ArrayList<AppliedOperation>();

    @Override
    public Segment install(InstallSegmentCommand command) {
        synchronized (lock) {
            // 第 1 步：先写入当前逻辑 Redis。
            Segment segment = store.install(command);
            // 第 2 步：写入成功后才进入可回放日志。
            operations.add(new AppliedInstall(command));
            return segment;
        }
    }

    @Override
    public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                            String allocId, int size, String requestFingerprint) {
        synchronized (lock) {
            // 第 1 步：真实原子拆段，包含全部身份与边界校验。
            Segment segment = store.allocate(sceneId, slotId, epoch, rangeId,
                    allocId, size, requestFingerprint);
            // 第 2 步：成功后记录操作，供 rollback 后重建已复制前缀。
            operations.add(new AppliedAllocation(sceneId, slotId, epoch, rangeId,
                    allocId, size, requestFingerprint));
            return segment;
        }
    }

    @Override
    public Segment getAllocation(String sceneId, int slotId, String allocId) {
        synchronized (lock) {
            return store.get(sceneId, slotId, allocId);
        }
    }

    @Override
    public SegmentState getState(String sceneId, int slotId) {
        synchronized (lock) {
            return store.getState(sceneId, slotId);
        }
    }

    /**
     * 回退最后一次成功 allocate，模拟新主缺少这条复制写入。
     *
     * <p>限制最后一次操作必须是 allocate：如果在目标写入后还有其他写入，
     * 继续回退会让演练覆盖多个不确定窗口，测试结果失去解释力。</p>
     */
    public void rollbackLastAllocation() {
        synchronized (lock) {
            if (operations.isEmpty()) {
                throw new AegisIdException("no operation to roll back");
            }
            AppliedOperation last = operations.get(operations.size() - 1);
            if (!(last instanceof AppliedAllocation)) {
                throw new AegisIdException("last operation is not an allocation");
            }

            // 第 1 步：移除尚未复制到新主的最后一次 allocate。
            List<AppliedOperation> replicated =
                    new ArrayList<AppliedOperation>(operations.subList(0,
                            operations.size() - 1));

            // 第 2 步：用已复制前缀重建一个全新的逻辑 Redis。
            // 这等价于从库提升为主后只拥有旧写入的前缀。
            AtomicSegmentStore rebuilt = new InMemoryAtomicSegmentStore();
            for (AppliedOperation operation : replicated) {
                operation.apply(rebuilt);
            }

            // 第 3 步：替换当前存储。旧存储对象不再被读取。
            operations.clear();
            operations.addAll(replicated);
            store = rebuilt;
        }
    }

    /** 当前成功写入次数；install 和 allocate 都计入。 */
    public int getSuccessfulWriteCount() {
        synchronized (lock) {
            return operations.size();
        }
    }

    /** 一条已经成功写入的原子操作。 */
    private abstract static class AppliedOperation {
        abstract void apply(AtomicSegmentStore target);
    }

    /** 已成功执行的 install 命令。 */
    private static final class AppliedInstall extends AppliedOperation {
        private final InstallSegmentCommand command;

        private AppliedInstall(InstallSegmentCommand command) {
            this.command = command;
        }

        @Override
        void apply(AtomicSegmentStore target) {
            target.install(command);
        }
    }

    /** 已成功执行的 allocate 命令。 */
    private static final class AppliedAllocation extends AppliedOperation {
        private final String sceneId;
        private final int slotId;
        private final long epoch;
        private final String rangeId;
        private final String allocId;
        private final int size;
        private final String requestFingerprint;

        private AppliedAllocation(String sceneId, int slotId, long epoch,
                                  String rangeId, String allocId, int size,
                                  String requestFingerprint) {
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.epoch = epoch;
            this.rangeId = rangeId;
            this.allocId = allocId;
            this.size = size;
            this.requestFingerprint = requestFingerprint;
        }

        @Override
        void apply(AtomicSegmentStore target) {
            target.allocate(sceneId, slotId, epoch, rangeId, allocId, size,
                    requestFingerprint);
        }
    }
}
