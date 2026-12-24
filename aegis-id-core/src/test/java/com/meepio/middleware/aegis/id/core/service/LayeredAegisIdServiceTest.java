package com.meepio.middleware.aegis.id.core.service;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntent;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntentStatus;
import com.meepio.middleware.aegis.id.core.intent.InMemoryAllocationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.InMemoryRangeAuthorizationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntentStatus;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;

import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LayeredAegisIdServiceTest {

    @Test
    public void shouldPersistRangeIntentBeforeDbAuthorizationAndReplayIt() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        SegmentAllocator allocator = new DefaultSegmentAllocator(
                new InMemoryAtomicSegmentStore());
        InMemoryRangeAuthorizationIntentStore rangeStore =
                new InMemoryRangeAuthorizationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                new InMemoryAllocationIntentStore(), 4, "jvm-1", rangeStore);

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = service.authorize("order", 3, "R-001", 100L,
                "owner", "fp-001");
        RangeGrant replay = service.authorize("order", 3, "R-001", 100L,
                "owner", "fp-001");

        assertEquals(RangeAuthorizationIntentStatus.GRANTED,
                rangeStore.load("R-001").getStatus());
        assertEquals(grant.getStart(), replay.getStart());
        assertEquals(grant.getEnd(), replay.getEnd());
    }

    @Test
    public void shouldRejectRangeIntentReplayWithDifferentSize() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        SegmentAllocator allocator = new DefaultSegmentAllocator(
                new InMemoryAtomicSegmentStore());
        InMemoryRangeAuthorizationIntentStore rangeStore =
                new InMemoryRangeAuthorizationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                new InMemoryAllocationIntentStore(), 4, "jvm-1", rangeStore);

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 100L, "owner", "fp-001");

        try {
            service.authorize("order", 3, "R-001", 200L, "owner", "fp-001");
            assertTrue("rangeId replay with another size must be rejected", false);
        } catch (AegisIdException expected) {
            assertEquals(100L, authority.getSlotState("order", 3).getAuthorizedEnd());
        }
    }

    @Test
    public void shouldMarkRangeIntentUncertainWhenAuthorizationFails() {
        AegisIdException failure = new AegisIdException("simulated db timeout");
        AegisIdAuthority failingAuthority = new ThrowingAuthorizationAuthority(failure);
        SegmentAllocator allocator = new DefaultSegmentAllocator(
                new InMemoryAtomicSegmentStore());
        InMemoryRangeAuthorizationIntentStore rangeStore =
                new InMemoryRangeAuthorizationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(failingAuthority,
                allocator, new InMemoryAllocationIntentStore(), 4, "jvm-1", rangeStore);

        try {
            service.authorize("order", 3, "R-001", 100L, "owner", "fp-001");
            assertTrue("authorization failure must be propagated", false);
        } catch (AegisIdException expected) {
            assertEquals(failure, expected);
        }
        assertEquals(RangeAuthorizationIntentStatus.UNCERTAIN,
                rangeStore.load("R-001").getStatus());
    }

    @Test
    public void shouldAuthorizeInstallAllocateAndGenerateLocalIds() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new DefaultSegmentAllocator(store);
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, 4, "jvm-1");

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 100L, "owner", "fp-001");

        long first = service.nextId("order", 3);
        long second = service.nextId("order", 3);

        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 0L), first);
        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 1L), second);
        assertTrue(authority.listAllocObservations("order").size() >= 1);
    }

    @Test
    public void shouldAllocateExplicitBatchIdempotently() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new DefaultSegmentAllocator(store);
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                new InMemoryAllocationIntentStore(), 4, "jvm-1");

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 100L, "owner", "fp-001");

        AllocObservation first = service.allocate("order", 3, "A-001", 10, "jvm-1");
        AllocObservation replay = service.allocate("order", 3, "A-001", 10, "jvm-1");

        assertEquals(0L, first.getStart());
        assertEquals(10L, first.getEnd());
        assertEquals(first.getAllocId(), replay.getAllocId());
        assertEquals(first.getStart(), replay.getStart());
        assertEquals(first.getEnd(), replay.getEnd());
    }

    @Test
    public void shouldRetrySameAllocIdAfterAllocationTimeout() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        FailOnceSegmentAllocator allocator = new FailOnceSegmentAllocator(
                new DefaultSegmentAllocator(new InMemoryAtomicSegmentStore()));
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, 1, "jvm-1");

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 100L, "owner", "fp-001");

        long first = service.nextId("order", 3);
        long second = service.nextId("order", 3);

        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 0L), first);
        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 1L), second);
        assertEquals(4, allocator.allocateCalls.size());
        assertEquals(allocator.allocateCalls.get(1), allocator.allocateCalls.get(2));
    }

    @Test
    public void shouldRecoverPendingIntentWithoutReusingRecoveredSegment() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        SegmentAllocator allocator = new DefaultSegmentAllocator(store);
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, 1, "jvm-1");

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.authorize("order", 3, "R-001", 100L, "owner", "fp-001");
        intentStore.save(new AllocationIntent("A-old", "order", 3, 1L,
                "R-001", 1, "jvm-1", AllocationIntentStatus.UNCERTAIN));

        java.util.List<Segment> recovered = service.recoverPendingAllocations();
        long next = service.nextId("order", 3);

        assertEquals(1, recovered.size());
        assertEquals(0L, recovered.get(0).getStart());
        assertEquals(1L, recovered.get(0).getEnd());
        assertEquals(1L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(next));
        assertEquals(AllocationIntentStatus.ALLOCATED, intentStore.load("A-old").getStatus());
    }

    @Test
    public void shouldAllocateDirectlyFromDbInDbOnlyModeWithoutTouchingRedis() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        NoRedisSegmentAllocator allocator = new NoRedisSegmentAllocator();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                new InMemoryAllocationIntentStore(), 4, "jvm-1");

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.freezeSlot("order", 3);
        service.promoteEpochToDbOnly("order", 3, 1L, 0L,
                "operator", "redis unavailable");

        long first = service.nextId("order", 3);
        long second = service.nextId("order", 3);
        AllocObservation observation = service.allocate("order", 3, "A-db-only",
                10, "jvm-1");
        AllocObservation replay = service.allocate("order", 3, "A-db-only",
                10, "jvm-1");

        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 0L), first);
        assertEquals(IdLayout.V1_SLOT8_SEQ55.encode(3, 1L), second);
        assertEquals(SlotRuntimeState.DB_ONLY,
                authority.getSlotState("order", 3).getRuntimeState());
        assertEquals(18L, authority.getSlotState("order", 3).getAuthorizedEnd());
        assertEquals(8L, observation.getStart());
        assertEquals(18L, observation.getEnd());
        assertEquals(8L, replay.getStart());
        assertEquals(18L, replay.getEnd());
        assertTrue(authority.listAllocObservations("order").size() >= 2);
        assertEquals(0, allocator.calls);
    }

    @Test
    public void shouldMarkDbOnlyIntentUncertainAndRecoverSameDbRangeAfterTimeout() {
        InMemoryAegisIdService delegate = new InMemoryAegisIdService(new AegisIdSettings());
        AegisIdException failure = new AegisIdException("simulated db response timeout");
        AegisIdAuthority authority = failAfterAuthorize(delegate, failure);
        NoRedisSegmentAllocator allocator = new NoRedisSegmentAllocator();
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, 4, "jvm-1", new InMemoryRangeAuthorizationIntentStore());

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.freezeSlot("order", 3);
        service.promoteEpochToDbOnly("order", 3, 1L, 0L,
                "operator", "redis unavailable");

        try {
            service.nextId("order", 3);
            assertTrue("db-only timeout must be propagated", false);
        } catch (AegisIdException expected) {
            assertEquals(failure, expected);
        }

        AllocationIntent uncertain = firstPendingIntent(intentStore);
        assertEquals(AllocationIntentStatus.UNCERTAIN, uncertain.getStatus());
        assertEquals(4L, delegate.getSlotState("order", 3).getAuthorizedEnd());

        long first = service.nextId("order", 3);
        assertEquals(0L, IdLayout.V1_SLOT8_SEQ55.decodeSequence(first));
        assertEquals(AllocationIntentStatus.ALLOCATED,
                intentStore.load(uncertain.getAllocId()).getStatus());
        assertEquals(0, allocator.calls);
    }

    @Test
    public void shouldRejectRecoveryOfDbOnlyIntentFromOldEpoch() {
        InMemoryAegisIdService authority = new InMemoryAegisIdService(new AegisIdSettings());
        NoRedisSegmentAllocator allocator = new NoRedisSegmentAllocator();
        InMemoryAllocationIntentStore intentStore = new InMemoryAllocationIntentStore();
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, 4, "jvm-1");

        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("order", 3, 1L, 1L, "owner");
        service.freezeSlot("order", 3);
        service.promoteEpochToDbOnly("order", 3, 1L, 0L,
                "operator", "redis rollback suspected");
        intentStore.save(new AllocationIntent("A-old-epoch", "order", 3, 1L,
                "R-old-epoch", 4, "jvm-1", AllocationIntentStatus.UNCERTAIN));

        try {
            service.recoverAllocation("order", 3, "A-old-epoch");
            assertTrue("old epoch intent must not be recovered", false);
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains("epoch is stale"));
        }
        assertEquals(AllocationIntentStatus.UNCERTAIN,
                intentStore.load("A-old-epoch").getStatus());
        assertEquals(0, allocator.calls);
    }

    private static final class FailOnceSegmentAllocator implements SegmentAllocator {
        private final SegmentAllocator delegate;
        private final java.util.List<String> allocateCalls =
                new java.util.ArrayList<String>();
        private int calls;

        private FailOnceSegmentAllocator(SegmentAllocator delegate) {
            this.delegate = delegate;
        }

        @Override
        public Segment install(InstallSegmentCommand command) {
            return delegate.install(command);
        }

        @Override
        public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                String allocId, int size, String requestFingerprint) {
            allocateCalls.add(allocId);
            calls++;
            if (calls == 2) {
                throw new AegisIdException("simulated redis timeout");
            }
            return delegate.allocate(sceneId, slotId, epoch, rangeId, allocId, size,
                    requestFingerprint);
        }

        @Override
        public Segment getAllocation(String sceneId, int slotId, String allocId) {
            return delegate.getAllocation(sceneId, slotId, allocId);
        }

        @Override
        public SegmentState getState(String sceneId, int slotId) {
            return delegate.getState(sceneId, slotId);
        }
    }

    /** 记录所有调用并在任一调用时失败，用于证明 DB_ONLY 路径没有访问 Redis。 */
    private static final class NoRedisSegmentAllocator implements SegmentAllocator {
        private int calls;

        @Override
        public Segment install(InstallSegmentCommand command) {
            calls++;
            throw new AegisIdException("redis must not be used in DB_ONLY mode");
        }

        @Override
        public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                String allocId, int size, String requestFingerprint) {
            calls++;
            throw new AegisIdException("redis must not be used in DB_ONLY mode");
        }

        @Override
        public Segment getAllocation(String sceneId, int slotId, String allocId) {
            calls++;
            throw new AegisIdException("redis must not be used in DB_ONLY mode");
        }

        @Override
        public SegmentState getState(String sceneId, int slotId) {
            calls++;
            throw new AegisIdException("redis must not be used in DB_ONLY mode");
        }
    }

    /** 构造 authorize 成功后响应丢失的 DB 权威代理，用于验证同 rangeId 恢复。 */
    private static AegisIdAuthority failAfterAuthorize(final AegisIdAuthority delegate,
                                                        final AegisIdException failure) {
        InvocationHandler handler = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                try {
                    Object result = method.invoke(delegate, args);
                    if ("authorize".equals(method.getName())) {
                        throw failure;
                    }
                    return result;
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        };
        return (AegisIdAuthority) Proxy.newProxyInstance(
                AegisIdAuthority.class.getClassLoader(),
                new Class<?>[]{AegisIdAuthority.class}, handler);
    }

    /** 找到第一个非 ALLOCATED 意图，测试中每个 DB_ONLY 申请只会产生一个。 */
    private static AllocationIntent firstPendingIntent(
            InMemoryAllocationIntentStore intentStore) {
        for (AllocationIntent intent : intentStore.loadAll()) {
            if (intent.getStatus() != AllocationIntentStatus.ALLOCATED) {
                return intent;
            }
        }
        throw new AssertionError("pending allocation intent not found");
    }

    /** 只用于验证 DB authorize 异常后的本地 range 意图状态。 */
    private static final class ThrowingAuthorizationAuthority
            implements AegisIdAuthority {
        private final AegisIdException failure;

        private ThrowingAuthorizationAuthority(AegisIdException failure) {
            this.failure = failure;
        }

        @Override
        public RangeGrant authorize(String sceneId, int slotId, String rangeId,
                long size, String owner, String requestFingerprint) {
            throw failure;
        }

        @Override
        public Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                long initialLocalSeq, String ownerApp) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public SlotState createSlot(String sceneId, int slotId, long epoch,
                long routeVersion, String owner) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public RangeGrant markRangeInstalled(String rangeId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public RangeGrant markRangeConsuming(String rangeId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public RangeGrant markRangeClosed(String rangeId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public AllocObservation recordAllocation(AllocObservation observation) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public void freezeSlot(String sceneId, int slotId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public void resumeSlot(String sceneId, int slotId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public SlotState promoteEpochToDbOnly(String sceneId, int slotId, long expectedEpoch,
                long safeAuthorizedEnd, String operator, String reason) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                long expectedEpoch, long expectedRouteVersion,
                String newRedisBucket, String operator, String reason) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public void closeScene(String sceneId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public Scene getScene(String sceneId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public List<Scene> listScenes(SceneQuery query) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public List<SlotState> listSlots(String sceneId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public SlotState getSlotState(String sceneId, int slotId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public RangeGrant getRangeGrant(String rangeId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public AllocObservation getAllocObservation(String allocId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public List<RangeGrant> listRangeGrants(String sceneId) {
            throw new UnsupportedOperationException("not used by this test");
        }

        @Override
        public List<AllocObservation> listAllocObservations(String sceneId) {
            throw new UnsupportedOperationException("not used by this test");
        }
    }
}
