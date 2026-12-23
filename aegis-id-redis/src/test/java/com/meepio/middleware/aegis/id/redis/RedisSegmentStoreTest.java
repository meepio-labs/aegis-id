package com.meepio.middleware.aegis.id.redis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RedisSegmentStoreTest {

    @Test
    public void shouldInstallAllocateReplayAndReadAllocation() {
        InMemoryRedisScriptExecutor executor = new InMemoryRedisScriptExecutor();
        RedisSegmentStore store = new RedisSegmentStore(executor);
        RangeGrant grant = new RangeGrant("R-001", "order", 3, 1L, 0L, 1000L,
                "owner", "fp-001");

        Segment installed = store.install(InstallSegmentCommand.first(grant, 1L, 1L));
        Segment first = store.allocate("order", 3, 1L, "R-001", "A-001",
                100, "A-001:jvm-1");
        Segment replay = store.allocate("order", 3, 1L, "R-001", "A-001",
                100, "A-001:jvm-1");
        Segment read = store.get("order", 3, "A-001");
        SegmentState state = store.getState("order", 3);

        assertEquals(0L, installed.getStart());
        assertEquals(0L, first.getStart());
        assertEquals(100L, first.getEnd());
        assertEquals(first.getStart(), replay.getStart());
        assertEquals(first.getEnd(), replay.getEnd());
        assertEquals(first.getAllocId(), read.getAllocId());
        // Redis GET_STATE 必须完整暴露对账所需的身份、代次、路由和边界。
        assertEquals("order", state.getSceneId());
        assertEquals(3, state.getSlotId());
        assertEquals(1L, state.getEpoch());
        assertEquals(1L, state.getRouteVersion());
        assertEquals("R-001", state.getRangeId());
        assertEquals(0L, state.getStart());
        assertEquals(1000L, state.getEnd());
        assertEquals(100L, state.getCursor());
        assertTrue(RedisKeys.stateKey("order", 3).contains(RedisKeys.hashTag("order", 3)));
        assertTrue(RedisKeys.allocKey("order", 3, "A-001")
                .contains(RedisKeys.hashTag("order", 3)));
    }

    @Test
    public void shouldRejectStaleEpoch() {
        InMemoryRedisScriptExecutor executor = new InMemoryRedisScriptExecutor();
        RedisSegmentStore store = new RedisSegmentStore(executor);
        RangeGrant grant = new RangeGrant("R-001", "order", 3, 2L, 0L, 1000L,
                "owner", "fp-001");
        store.install(InstallSegmentCommand.first(grant, 1L, 2L));

        try {
            store.allocate("order", 3, 1L, "R-001", "A-001", 100, "A-001:jvm-1");
            fail("stale epoch should be rejected");
        } catch (AegisIdException expected) {
        }
    }

    @Test
    public void shouldKeepLargeSequenceBoundariesExact() {
        InMemoryRedisScriptExecutor executor = new InMemoryRedisScriptExecutor();
        RedisSegmentStore store = new RedisSegmentStore(executor);
        long start = (1L << 53) + 1L;
        RangeGrant grant = new RangeGrant("R-large", "order", 3, 1L,
                start, start + 2L, "owner", "fp-large");

        store.install(InstallSegmentCommand.first(grant, 1L, 1L));
        Segment segment = store.allocate("order", 3, 1L, "R-large",
                "A-large", 1, "A-large:jvm-1");

        assertEquals(start, segment.getStart());
        assertEquals(start + 1L, segment.getEnd());
    }

    @Test
    public void allocateScriptShouldNotConvertSequenceBoundariesToLuaNumber() {
        assertTrue(RedisScripts.ALLOCATE.contains("addDecimal(cursor, size)"));
        assertFalse(RedisScripts.ALLOCATE.contains("tonumber(ARGV[6])"));
        assertFalse(RedisScripts.ALLOCATE.contains(
                "tonumber(redis.call('HGET', stateKey, 'cursor'))"));
    }
}
