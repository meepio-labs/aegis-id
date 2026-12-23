package com.meepio.middleware.aegis.id.core.segment;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class InMemoryAtomicSegmentStoreTest {

    @Test
    public void shouldInstallAllocateAndReplayAllocId() {
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        RangeGrant grant = new RangeGrant("R-001", "order", 3, 1L, 0L, 1000L,
                "owner", "fp-001");
        Segment installed = store.install(InstallSegmentCommand.first(grant, 1L, 1L));
        Segment first = store.allocate("order", 3, 1L, "R-001", "A-001",
                100, "A-001:jvm-1");
        Segment replay = store.allocate("order", 3, 1L, "R-001", "A-001",
                100, "A-001:jvm-1");
        Segment second = store.allocate("order", 3, 1L, "R-001", "A-002",
                50, "A-002:jvm-1");

        assertEquals(0L, installed.getStart());
        assertEquals(0L, first.getStart());
        assertEquals(first, replay);
        assertEquals(100L, second.getStart());
        assertEquals(150L, second.getEnd());
    }

    @Test
    public void shouldExposeInstalledStateForReconciliation() {
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        RangeGrant grant = new RangeGrant("R-001", "order", 3, 1L, 0L, 1000L,
                "owner", "fp-001");
        store.install(InstallSegmentCommand.first(grant, 7L, 1L));
        store.allocate("order", 3, 1L, "R-001", "A-001", 100, "A-001:jvm-1");

        SegmentState state = store.getState("order", 3);

        // 对账只读取身份、代次、路由、授权红线和拆段游标，不能推进状态。
        assertEquals("order", state.getSceneId());
        assertEquals(3, state.getSlotId());
        assertEquals(1L, state.getEpoch());
        assertEquals(7L, state.getRouteVersion());
        assertEquals("R-001", state.getRangeId());
        assertEquals(0L, state.getStart());
        assertEquals(1000L, state.getEnd());
        assertEquals(100L, state.getCursor());
    }

    @Test
    public void shouldRejectStaleEpochAndRangeMismatch() {
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        RangeGrant grant = new RangeGrant("R-001", "order", 3, 2L, 0L, 1000L,
                "owner", "fp-001");
        store.install(InstallSegmentCommand.first(grant, 1L, 2L));

        try {
            store.allocate("order", 3, 1L, "R-001", "A-001", 100, "A-001:jvm-1");
            fail("stale epoch should be rejected");
        } catch (AegisIdException expected) {
        }
        try {
            store.allocate("order", 3, 2L, "R-002", "A-001", 100, "A-001:jvm-1");
            fail("range mismatch should be rejected");
        } catch (AegisIdException expected) {
        }
    }

    @Test
    public void shouldReplaceOnlyExhaustedRangeAtExactBoundary() {
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        RangeGrant firstGrant = new RangeGrant("R-001", "order", 3, 1L,
                0L, 100L, "owner", "fp-001");
        store.install(InstallSegmentCommand.first(firstGrant, 1L, 1L));
        store.allocate("order", 3, 1L, "R-001", "A-001", 100, "A-001:jvm-1");
        RangeGrant secondGrant = new RangeGrant("R-002", "order", 3, 1L,
                100L, 200L, "owner", "fp-002");

        Segment replaced = store.install(InstallSegmentCommand.replace(secondGrant,
                1L, 1L, "R-001", 100L));

        assertEquals(100L, replaced.getStart());
        assertEquals(200L, replaced.getEnd());
    }

    @Test
    public void shouldRejectReplacementBeforeOldRangeExhausted() {
        InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
        RangeGrant firstGrant = new RangeGrant("R-001", "order", 3, 1L,
                0L, 100L, "owner", "fp-001");
        store.install(InstallSegmentCommand.first(firstGrant, 1L, 1L));
        store.allocate("order", 3, 1L, "R-001", "A-001", 10, "A-001:jvm-1");
        RangeGrant secondGrant = new RangeGrant("R-002", "order", 3, 1L,
                100L, 200L, "owner", "fp-002");

        try {
            store.install(InstallSegmentCommand.replace(secondGrant, 1L, 1L,
                    "R-001", 100L));
            fail("replacement before exhaustion should be rejected");
        } catch (AegisIdException expected) {
        }
    }
}
