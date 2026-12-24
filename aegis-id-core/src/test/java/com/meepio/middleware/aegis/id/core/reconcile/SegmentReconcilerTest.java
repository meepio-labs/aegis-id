package com.meepio.middleware.aegis.id.core.reconcile;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * SegmentReconciler 的核心对账语义测试。
 *
 * <p>测试刻意使用内存 DB 权威和内存原子拆段存储：对账器的价值在于比较
 * 两份状态并输出稳定 issue，而不是验证 Redis/MySQL 网络行为。网络故障
 * 由 ReconciliationJob 的异常隔离测试覆盖。</p>
 */
public class SegmentReconcilerTest {

    @Test
    public void shouldReportHealthyWhenDbRedisAndAllocObservationsMatch() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new DefaultSegmentAllocator(store);
        SegmentReconciler reconciler = new SegmentReconciler(authority, allocator);

        // Step 1：创建场景、槽和 DB 授权。初始序列从 0 开始，授权 [0,100)。
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = authority.authorize("order", 3, "R-001", 100L,
                "owner", "fp-range-001");

        // Step 2：把授权安装到 Redis，并把 DB 授权状态推进为 INSTALLED。
        allocator.install(InstallSegmentCommand.first(grant, 1L, 1L));
        authority.markRangeInstalled("R-001");

        // Step 3：Redis 原子拆出 [0,40)，DB 只记录观测，不参与本地发号。
        Segment segment = allocator.allocate("order", 3, 1L, "R-001",
                "A-001", 40, "A-001:jvm-1");
        authority.recordAllocation(new AllocObservation(segment.getAllocId(),
                segment.getSceneId(), segment.getSlotId(), segment.getEpoch(),
                segment.getRangeId(), segment.getStart(), segment.getEnd(),
                "jvm-1"));

        ReconciliationReport report = reconciler.reconcile("order", 3);

        assertTrue("matched DB/Redis/alloc state should be healthy", report.isHealthy());
        assertFalse(report.hasCritical());
    }

    @Test
    public void shouldReportCriticalWhenRedisEpochRollsBackInNormalMode() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new StaleEpochAllocator(
                new DefaultSegmentAllocator(store), 0L);
        SegmentReconciler reconciler = new SegmentReconciler(authority, allocator);

        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = authority.authorize("order", 3, "R-001", 100L,
                "owner", "fp-range-001");
        allocator.install(InstallSegmentCommand.first(grant, 1L, 1L));
        authority.markRangeInstalled("R-001");

        ReconciliationReport report = reconciler.reconcile("order", 3);
        ReconciliationIssue issue = findIssue(report, "REDIS_EPOCH_ROLLBACK");

        assertEquals(ReconciliationSeverity.CRITICAL, issue.getSeverity());
        assertFalse(report.isHealthy());
        assertTrue(report.hasCritical());
    }

    @Test
    public void shouldDowngradeRedisEpochRollbackToWarnInDbOnlyMode() {
        FixedSlotAuthority authority = new FixedSlotAuthority(
                new SlotState("order", 3, 2L, 1L, SlotRuntimeState.DB_ONLY,
                        100L, 100L, "control-plane", 2L),
                new RangeGrant("R-001", "order", 3, 1L, 0L, 100L,
                        "owner", "fp-range-001", RangeGrantStatus.INSTALLED));
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new DefaultSegmentAllocator(store);
        SegmentReconciler reconciler = new SegmentReconciler(authority, allocator);

        // Redis 仍是旧代 epoch=1，DB 已通过控制面提升到 epoch=2 并进入 DB_ONLY。
        allocator.install(InstallSegmentCommand.first(
                new RangeGrant("R-001", "order", 3, 1L, 0L, 100L,
                        "owner", "fp-range-001"), 1L, 1L));

        ReconciliationReport report = reconciler.reconcile("order", 3);
        ReconciliationIssue issue = findIssue(report, "REDIS_EPOCH_ROLLBACK");

        assertEquals(ReconciliationSeverity.WARN, issue.getSeverity());
        assertFalse("DB_ONLY with isolated old Redis state is not healthy", report.isHealthy());
    }

    @Test
    public void shouldDistinguishObservedAndUncertainMissingAllocations() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new MissingAllocationAllocator(
                new DefaultSegmentAllocator(store));
        SegmentReconciler reconciler = new SegmentReconciler(authority, allocator);

        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = authority.authorize("order", 3, "R-001", 100L,
                "owner", "fp-range-001");
        allocator.install(InstallSegmentCommand.first(grant, 1L, 1L));
        authority.markRangeInstalled("R-001");

        // OBSERVED 表示 Redis 曾经确认过，丢失更怀疑主从回退，必须 CRITICAL。
        authority.recordAllocation(new AllocObservation("A-001", "order", 3,
                1L, "R-001", 0L, 40L, "jvm-1"));
        // UNCERTAIN 表示本来就无法确认请求是否成功，缺失先降为 WARN。
        authority.recordAllocation(new AllocObservation("A-002", "order", 3,
                1L, "R-001", 40L, 60L, "jvm-1",
                "A-002:jvm-1", AllocStatus.UNCERTAIN));

        ReconciliationReport report = reconciler.reconcile("order", 3);
        List<ReconciliationIssue> issues = issuesByCode(report, "REDIS_ALLOC_MISSING");

        assertEquals(2, issues.size());
        assertTrue(containsSeverity(issues, ReconciliationSeverity.CRITICAL));
        assertTrue(containsSeverity(issues, ReconciliationSeverity.WARN));
        assertTrue(report.hasCritical());
    }

    @Test
    public void reconciliationJobShouldCatchInfrastructureFailureAndContinue() {
        FailingAuthority authority = new FailingAuthority();
        SegmentAllocator allocator = new DefaultSegmentAllocator(
                new InMemoryAtomicSegmentStore());
        SegmentReconciler reconciler = new SegmentReconciler(authority, allocator);
        RecordingListener listener = new RecordingListener();
        ReconciliationJob job = new ReconciliationJob(reconciler, listener,
                Arrays.asList(ReconciliationTarget.of("order", 3)));

        // ScheduledExecutorService 会在 Runnable 抛错后取消后续调度，
        // 因此这里必须验证 Job 自己把异常交给监听器且不继续上抛。
        job.run();

        assertEquals(1, listener.errors.size());
        assertSame(authority.failure, listener.errors.get(0).error);
        assertTrue(listener.reports.isEmpty());
    }

    private static ReconciliationIssue findIssue(ReconciliationReport report, String code) {
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getCode().equals(code)) {
                return issue;
            }
        }
        throw new AssertionError("issue not found: " + code);
    }

    private static List<ReconciliationIssue> issuesByCode(ReconciliationReport report,
                                                          String code) {
        List<ReconciliationIssue> result = new ArrayList<ReconciliationIssue>();
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getCode().equals(code)) {
                result.add(issue);
            }
        }
        return result;
    }

    private static boolean containsSeverity(List<ReconciliationIssue> issues,
                                            ReconciliationSeverity severity) {
        for (ReconciliationIssue issue : issues) {
            if (issue.getSeverity() == severity) {
                return true;
            }
        }
        return false;
    }

    /** 模拟 Redis 主从切换后 state epoch 回退，其余状态保持一致。 */
    private static final class StaleEpochAllocator implements SegmentAllocator {
        private final SegmentAllocator delegate;
        private final long staleEpoch;

        private StaleEpochAllocator(SegmentAllocator delegate, long staleEpoch) {
            this.delegate = delegate;
            this.staleEpoch = staleEpoch;
        }

        @Override
        public Segment install(InstallSegmentCommand command) {
            return delegate.install(command);
        }

        @Override
        public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                                String allocId, int size, String requestFingerprint) {
            return delegate.allocate(sceneId, slotId, epoch, rangeId, allocId,
                    size, requestFingerprint);
        }

        @Override
        public Segment getAllocation(String sceneId, int slotId, String allocId) {
            return delegate.getAllocation(sceneId, slotId, allocId);
        }

        @Override
        public SegmentState getState(String sceneId, int slotId) {
            SegmentState state = delegate.getState(sceneId, slotId);
            if (state == null) {
                return null;
            }
            return new SegmentState(state.getSceneId(), state.getSlotId(),
                    staleEpoch, state.getRouteVersion(), state.getRangeId(),
                    state.getStart(), state.getEnd(), state.getCursor());
        }
    }

    /** 模拟 Redis alloc 幂等记录全部丢失，但槽级 state 仍存在。 */
    private static final class MissingAllocationAllocator implements SegmentAllocator {
        private final SegmentAllocator delegate;

        private MissingAllocationAllocator(SegmentAllocator delegate) {
            this.delegate = delegate;
        }

        @Override
        public Segment install(InstallSegmentCommand command) {
            return delegate.install(command);
        }

        @Override
        public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                                String allocId, int size, String requestFingerprint) {
            return delegate.allocate(sceneId, slotId, epoch, rangeId, allocId,
                    size, requestFingerprint);
        }

        @Override
        public Segment getAllocation(String sceneId, int slotId, String allocId) {
            return null;
        }

        @Override
        public SegmentState getState(String sceneId, int slotId) {
            return delegate.getState(sceneId, slotId);
        }
    }

    /** 固定返回一个 DB_ONLY 槽状态，用于隔离控制面降级语义。 */
    private static class FixedSlotAuthority implements AegisIdAuthority {
        private final SlotState slot;
        private final RangeGrant grant;
        private final InMemoryAegisIdService delegate =
                new InMemoryAegisIdService(new AegisIdSettings());

        private FixedSlotAuthority(SlotState slot, RangeGrant grant) {
            this.slot = slot;
            this.grant = grant;
        }

        @Override
        public Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                                 long initialLocalSeq, String ownerApp) {
            return delegate.createScene(sceneId, mode, layout, initialLocalSeq, ownerApp);
        }

        @Override
        public SlotState createSlot(String sceneId, int slotId, long epoch,
                                    long routeVersion, String owner) {
            return delegate.createSlot(sceneId, slotId, epoch, routeVersion, owner);
        }

        @Override
        public RangeGrant authorize(String sceneId, int slotId, String rangeId,
                                    long size, String owner, String requestFingerprint) {
            return delegate.authorize(sceneId, slotId, rangeId, size, owner,
                    requestFingerprint);
        }

        @Override
        public RangeGrant markRangeInstalled(String rangeId) {
            return delegate.markRangeInstalled(rangeId);
        }

        @Override
        public RangeGrant markRangeConsuming(String rangeId) {
            return delegate.markRangeConsuming(rangeId);
        }

        @Override
        public RangeGrant markRangeClosed(String rangeId) {
            return delegate.markRangeClosed(rangeId);
        }

        @Override
        public AllocObservation recordAllocation(AllocObservation observation) {
            return delegate.recordAllocation(observation);
        }

        @Override
        public void freezeSlot(String sceneId, int slotId) {
            delegate.freezeSlot(sceneId, slotId);
        }

        @Override
        public void resumeSlot(String sceneId, int slotId) {
            delegate.resumeSlot(sceneId, slotId);
        }

        @Override
        public SlotState promoteEpochToDbOnly(String sceneId, int slotId,
                                               long expectedEpoch,
                                               long safeAuthorizedEnd, String operator,
                                               String reason) {
            return delegate.promoteEpochToDbOnly(sceneId, slotId, expectedEpoch,
                    safeAuthorizedEnd, operator, reason);
        }

        @Override
        public SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                                               long expectedEpoch,
                                               long expectedRouteVersion,
                                               String newRedisBucket,
                                               String operator, String reason) {
            return delegate.resumeSlotFromDbOnly(sceneId, slotId, expectedEpoch,
                    expectedRouteVersion, newRedisBucket, operator, reason);
        }

        @Override
        public void closeScene(String sceneId) {
            delegate.closeScene(sceneId);
        }

        @Override
        public Scene getScene(String sceneId) {
            return delegate.getScene(sceneId);
        }

        @Override
        public List<Scene> listScenes(SceneQuery query) {
            return delegate.listScenes(query);
        }

        @Override
        public List<SlotState> listSlots(String sceneId) {
            return delegate.listSlots(sceneId);
        }

        @Override
        public SlotState getSlotState(String sceneId, int slotId) {
            return slot;
        }

        @Override
        public RangeGrant getRangeGrant(String rangeId) {
            return delegate.getRangeGrant(rangeId);
        }

        @Override
        public AllocObservation getAllocObservation(String allocId) {
            return delegate.getAllocObservation(allocId);
        }

        @Override
        public List<RangeGrant> listRangeGrants(String sceneId) {
            return Arrays.asList(grant);
        }

        @Override
        public List<AllocObservation> listAllocObservations(String sceneId) {
            return delegate.listAllocObservations(sceneId);
        }
    }

    /** 模拟 DB 权威不可读。 */
    private static final class FailingAuthority extends FixedSlotAuthority {
        private final AegisIdException failure =
                new AegisIdException("simulated db read failure");

        private FailingAuthority() {
            super(new SlotState("order", 3, 1L, 1L, SlotRuntimeState.NORMAL,
                    0L, 1L, "owner", 1L),
                    new RangeGrant("R-001", "order", 3, 1L, 0L, 1L,
                            "owner", "fp-range-001"));
        }

        @Override
        public SlotState getSlotState(String sceneId, int slotId) {
            throw failure;
        }
    }

    /** 捕获报告和基础设施异常，供断言使用。 */
    private static final class RecordingListener implements ReconciliationAlertListener {
        private final List<ReconciliationReport> reports =
                new ArrayList<ReconciliationReport>();
        private final List<ErrorRecord> errors = new ArrayList<ErrorRecord>();

        @Override
        public void onReport(ReconciliationReport report) {
            reports.add(report);
        }

        @Override
        public void onError(String sceneId, int slotId, RuntimeException error) {
            errors.add(new ErrorRecord(sceneId, slotId, error));
        }
    }

    /** 监听器捕获的最小错误上下文。 */
    private static final class ErrorRecord {
        private final String sceneId;
        private final int slotId;
        private final RuntimeException error;

        private ErrorRecord(String sceneId, int slotId, RuntimeException error) {
            this.sceneId = sceneId;
            this.slotId = slotId;
            this.error = error;
        }
    }
}
