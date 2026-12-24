package com.meepio.middleware.aegis.id.drill;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntent;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntentStatus;
import com.meepio.middleware.aegis.id.core.intent.InMemoryAllocationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.InMemoryRangeAuthorizationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntentStatus;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.core.service.LayeredAegisIdService;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Aegis ID 协议级故障演练。
 *
 * <p>这些测试不启动真实 DB / Redis，而是固定注入协议中最容易出错的窗口，
 * 让每次故障都可以复现。它们验证的是平台边界：不确定结果如何标记、
 * 如何用同一个幂等键恢复、Redis 回退为什么不能自动重新领号，以及序列
 * 接近容量时为什么必须停止而不是回绕。</p>
 */
public class AegisIdFaultDrillTest {

    private static final String SCENE = "order";
    private static final int SLOT = 3;

    @Test
    public void shouldReplaySameRangeIdWhenDbCommitResponseIsLost() {
        InMemoryAegisIdService realAuthority = prepareAuthority(SCENE, SLOT, 0L);
        FaultInjectionAuthority authority = new FaultInjectionAuthority(realAuthority);
        InMemoryRangeAuthorizationIntentStore rangeStore =
                new InMemoryRangeAuthorizationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority,
                memoryAllocator(), new InMemoryAllocationIntentStore(), 4,
                "jvm-1", rangeStore);

        authority.failOnAuthorizeResponseOnce();
        try {
            service.authorize(SCENE, SLOT, "R-001", 100L, "owner", "fp-001");
            fail("db response loss must be visible to caller");
        } catch (AegisIdException expected) {
            assertEquals(1, authority.getTriggeredFailures());
        }

        // DB 已经提交，但调用方只能知道“不确定”，不能知道具体结果。
        assertEquals(RangeAuthorizationIntentStatus.UNCERTAIN,
                rangeStore.load("R-001").getStatus());
        assertEquals(1, realAuthority.listRangeGrants(SCENE).size());

        // 重试必须复用 rangeId；DB 幂等返回原授权，不能推进第二次边界。
        RangeGrant replay = service.authorize(SCENE, SLOT, "R-001", 100L,
                "owner", "fp-001");
        assertEquals(0L, replay.getStart());
        assertEquals(100L, replay.getEnd());
        assertEquals(RangeAuthorizationIntentStatus.GRANTED,
                rangeStore.load("R-001").getStatus());
        assertEquals(100L, realAuthority.getSlotState(SCENE, SLOT).getAuthorizedEnd());
    }

    @Test
    public void shouldReplaySameAllocIdWhenRedisResponseIsLost() {
        InMemoryAegisIdService authority = prepareAuthority(SCENE, SLOT, 0L);
        authority.authorize(SCENE, SLOT, "R-001", 100L, "owner", "fp-001");
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        FaultInjectionSegmentAllocator allocator = new FaultInjectionSegmentAllocator(
                new DefaultSegmentAllocator(store));
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority,
                allocator, intentStore, 4, "jvm-1");

        allocator.failOnAllocateResponseOnce();
        try {
            service.nextId(SCENE, SLOT);
            fail("redis response loss must be visible to caller");
        } catch (AegisIdException expected) {
            assertEquals(1, allocator.getTriggeredFailures());
        }

        // Redis 已经写入，但 JVM 只能把 allocId 标记为 UNCERTAIN。
        AllocationIntent uncertain = onlyIntent(intentStore);
        assertEquals(AllocationIntentStatus.UNCERTAIN, uncertain.getStatus());

        // 第二次 nextId 走 pendingIntent 重试，必须复用原 allocId。
        long id = service.nextId(SCENE, SLOT);
        assertEquals(0L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(id));
        assertEquals(2, allocator.getAllocateCalls());

        // 幂等命中原区间，cursor 不能被推进两次。
        assertEquals(4L, store.getState(SCENE, SLOT).getCursor());
        assertEquals(AllocationIntentStatus.ALLOCATED,
                onlyIntent(intentStore).getStatus());
    }

    @Test
    public void shouldRecoverUncertainAllocationAfterRestartAndSkipOldBatch() {
        InMemoryAegisIdService authority = prepareAuthority(SCENE, SLOT, 0L);
        authority.authorize(SCENE, SLOT, "R-001", 100L, "owner", "fp-001");
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        FaultInjectionSegmentAllocator allocator = new FaultInjectionSegmentAllocator(
                new DefaultSegmentAllocator(store));
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService firstProcess = new LayeredAegisIdService(authority,
                allocator, intentStore, 4, "jvm-before-restart");

        allocator.failOnAllocateResponseOnce();
        try {
            firstProcess.nextId(SCENE, SLOT);
            fail("redis response loss must be visible to first process");
        } catch (AegisIdException expected) {
            assertEquals(1, allocator.getTriggeredFailures());
        }

        // 模拟进程重启：authority、Redis 和本地意图文件保留，JVM buffer 丢失。
        LayeredAegisIdService restarted = new LayeredAegisIdService(authority,
                allocator, intentStore, 4, "jvm-after-restart");
        List<Segment> recovered = restarted.recoverPendingAllocations();

        assertEquals(1, recovered.size());
        assertEquals(0L, recovered.get(0).getStart());
        assertEquals(4L, recovered.get(0).getEnd());

        // 恢复出的旧批次只做审计，不重新进入 JVM buffer；新进程从 cursor=4 继续。
        long id = restarted.nextId(SCENE, SLOT);
        assertEquals(4L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(id));
        assertEquals(8L, store.getState(SCENE, SLOT).getCursor());
        assertEquals(2, authority.listAllocObservations(SCENE).size());
    }

    @Test
    public void shouldDetectRedisRollbackAndPromoteEpochInsteadOfRefetching() {
        InMemoryAegisIdService authority = prepareAuthority(SCENE, SLOT, 0L);
        authority.authorize(SCENE, SLOT, "R-001", 100L, "owner", "fp-001");
        ReplayingSegmentAllocator allocator = new ReplayingSegmentAllocator();
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority,
                allocator, intentStore, 4, "jvm-1");

        long firstId = service.nextId(SCENE, SLOT);
        assertEquals(0L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(firstId));
        AllocationIntent oldIntent = onlyIntent(intentStore);

        // 模拟旧主写入 [0,4)，但从库提升时没有复制这次写入。
        allocator.rollbackLastAllocation();
        SegmentState rolledBack = allocator.getState(SCENE, SLOT);
        assertEquals(0L, rolledBack.getCursor());
        assertNull(allocator.getAllocation(SCENE, SLOT, oldIntent.getAllocId()));

        // 对账器必须把 OBSERVED alloc 丢失识别为 CRITICAL，而不是当作普通延迟。
        ReconciliationReport report = new SegmentReconciler(authority, allocator)
                .reconcile(SCENE, SLOT);
        assertTrue(report.hasCritical());
        assertTrue(hasIssue(report, "REDIS_ALLOC_MISSING"));

        // 正确控制面动作：冻结 → 以已授权前沿提升 epoch，不刷新旧 Redis 状态。
        service.freezeSlot(SCENE, SLOT);
        SlotState promoted = service.promoteEpochToDbOnly(SCENE, SLOT, 1L, 100L,
                "drill-operator", "redis rollback drill");
        assertEquals(2L, promoted.getEpoch());
        assertEquals(2L, promoted.getRouteVersion());
        assertEquals(SlotRuntimeState.DB_ONLY, promoted.getRuntimeState());
        assertEquals(100L, promoted.getAuthorizedEnd());
        assertEquals(RangeGrantStatus.ABANDONED,
                authority.getRangeGrant("R-001").getStatus());

        // 旧代 rangeId 重放必须被拒绝，不能把废弃区间重新解释为可用。
        try {
            service.authorize(SCENE, SLOT, "R-001", 100L, "owner", "fp-001");
            fail("old epoch range replay must be rejected");
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains("stale epoch"));
        }

        // JVM 已合法拿到的本地存量可以继续消费；耗尽后走 DB_ONLY 直拆路径，
        // 自动创建新 DB 小批授权，但绝不重新读取或修复旧 Redis 状态。
        assertEquals(1L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(
                service.nextId(SCENE, SLOT)));
        assertEquals(2L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(
                service.nextId(SCENE, SLOT)));
        assertEquals(3L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(
                service.nextId(SCENE, SLOT)));
        long recoveredId = service.nextId(SCENE, SLOT);
        assertEquals(100L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(recoveredId));
        assertEquals(104L, authority.getSlotState(SCENE, SLOT)
                .getAuthorizedEnd());
        assertEquals(1, allocator.getSuccessfulWriteCount());
        assertEquals(0L, allocator.getState(SCENE, SLOT).getCursor());
    }

    @Test
    public void shouldKeepSegmentsDisjointWhenManyConsumersRefillTogether() throws Exception {
        InMemoryAegisIdService authority = prepareAuthority(SCENE, SLOT, 0L);
        authority.authorize(SCENE, SLOT, "R-001", 128L, "owner", "fp-001");
        SegmentAllocator allocator = new DefaultSegmentAllocator(
                new InMemoryAtomicSegmentStore());

        int consumerCount = 8;
        int idsPerConsumer = 8;
        List<LayeredAegisIdService> services = new ArrayList<LayeredAegisIdService>();
        for (int i = 0; i < consumerCount; i++) {
            services.add(new LayeredAegisIdService(authority, allocator,
                    new InMemoryAllocationIntentStore(), 4, "jvm-" + i));
        }

        ExecutorService executor = Executors.newFixedThreadPool(consumerCount);
        List<Callable<List<Long>>> tasks = new ArrayList<Callable<List<Long>>>();
        for (final LayeredAegisIdService service : services) {
            tasks.add(new Callable<List<Long>>() {
                @Override
                public List<Long> call() {
                    List<Long> ids = new ArrayList<Long>();
                    for (int i = 0; i < idsPerConsumer; i++) {
                        ids.add(service.nextId(SCENE, SLOT));
                    }
                    return ids;
                }
            });
        }

        Set<Long> uniqueIds = new HashSet<Long>();
        Set<Long> sequences = new HashSet<Long>();
        try {
            List<Future<List<Long>>> results = executor.invokeAll(tasks);
            for (Future<List<Long>> result : results) {
                for (Long id : result.get()) {
                    assertTrue(uniqueIds.add(id));
                    assertEquals(SLOT, IdLayout.V1_SLOT8_SEQ55.decodeSlot(id));
                    assertTrue(sequences.add(IdLayout.V1_SLOT8_SEQ55.decodeSequence(id)));
                }
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(consumerCount * idsPerConsumer, uniqueIds.size());
        assertEquals(consumerCount * idsPerConsumer, sequences.size());
        // 双缓冲会在后台预取下一段，因此并发补段允许产生尾部跳号。
        // 本演练只断言安全不变量：ID 全局不重复、槽位正确、未越过授权边界。
        for (Long sequence : sequences) {
            assertTrue(sequence.longValue() >= 0L);
            assertTrue(sequence.longValue() < 128L);
        }
    }

    @Test
    public void shouldStopBeforeSequenceWraparound() {
        long maxSequence = IdLayout.V1_SLOT8_SEQ55.maxSequence();
        InMemoryAegisIdService authority = prepareAuthority(SCENE, SLOT,
                maxSequence - 4L);
        authority.authorize(SCENE, SLOT, "R-final", 4L, "owner", "fp-final");
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new DefaultSegmentAllocator(store);
        LayeredAegisIdService service = new LayeredAegisIdService(authority,
                allocator, new InMemoryAllocationIntentStore(), 4, "jvm-1");

        List<Long> ids = new ArrayList<Long>();
        for (int i = 0; i < 3; i++) {
            ids.add(service.nextId(SCENE, SLOT));
        }
        assertEquals(maxSequence - 4L,
                IdLayout.V1_SLOT8_SEQ55.decodeSequence(ids.get(0)));
        assertEquals(maxSequence - 3L,
                IdLayout.V1_SLOT8_SEQ55.decodeSequence(ids.get(1)));
        assertEquals(maxSequence - 2L,
                IdLayout.V1_SLOT8_SEQ55.decodeSequence(ids.get(2)));

        // 最后一个序列可以发出，但后续补段必须失败，禁止回绕到 0。
        assertEquals(maxSequence - 1L,
                IdLayout.V1_SLOT8_SEQ55.decodeSequence(service.nextId(SCENE, SLOT)));
        try {
            service.nextId(SCENE, SLOT);
            fail("sequence capacity must stop allocation");
        } catch (AegisIdException expected) {
            assertEquals(maxSequence, store.getState(SCENE, SLOT).getCursor());
        }

        // DB 也不能继续授权超过布局容量的新号段。
        try {
            authority.authorize(SCENE, SLOT, "R-after-final", 1L, "owner",
                    "fp-after-final");
            fail("authorization beyond sequence capacity must be rejected");
        } catch (AegisIdException expected) {
            assertEquals(maxSequence,
                    authority.getSlotState(SCENE, SLOT).getAuthorizedEnd());
        }
    }

    private static SegmentAllocator memoryAllocator() {
        return new DefaultSegmentAllocator(new InMemoryAtomicSegmentStore());
    }

    private static InMemoryAegisIdService prepareAuthority(String sceneId, int slotId,
                                                           long initialLocalSeq) {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(
                new AegisIdSettings());
        authority.createScene(sceneId, IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, initialLocalSeq, "drill-app");
        authority.createSlot(sceneId, slotId, 1L, 1L, "drill-owner");
        return authority;
    }

    private static AllocationIntent onlyIntent(InMemoryAllocationIntentStore store) {
        Collection<AllocationIntent> intents = store.loadAll();
        assertEquals(1, intents.size());
        return intents.iterator().next();
    }

    private static boolean hasIssue(ReconciliationReport report, String code) {
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getCode().equals(code)) {
                return true;
            }
        }
        return false;
    }
}
