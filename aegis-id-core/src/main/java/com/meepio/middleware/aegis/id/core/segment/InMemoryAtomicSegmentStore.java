package com.meepio.middleware.aegis.id.core.segment;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 原子号段存储的内存实现。
 *
 * <p>只用于测试与本地开发；生产环境必须使用 Redis Lua 或等价的原子实现。</p>
 */
public final class InMemoryAtomicSegmentStore implements AtomicSegmentStore {
    private final Object lock = new Object();
    private final Map<String, State> states = new ConcurrentHashMap<String, State>();
    private final Map<String, Segment> allocations = new ConcurrentHashMap<String, Segment>();
    private final Map<String, String> fingerprints = new ConcurrentHashMap<String, String>();

    @Override
    public Segment install(InstallSegmentCommand command) {
        if (command == null || command.getGrant() == null) {
            throw new AegisIdException("install command must not be null");
        }
        RangeGrant grant = command.getGrant();
        synchronized (lock) {
            String slotKey = slotKey(grant.getSceneId(), grant.getSlotId());
            State state = states.get(slotKey);
            if (state == null) {
                if (command.getExpectedOldRangeId() != null || command.getExpectedOldEnd() != null) {
                    throw new AegisIdException("first install must not expect an old range");
                }
                states.put(slotKey, new State(grant, command.getRouteVersion()));
                return new Segment(grant.getSceneId(), grant.getSlotId(), grant.getEpoch(),
                        grant.getRangeId(), null, grant.getStart(), grant.getEnd());
            }

            boolean sameInstall = state.rangeId.equals(grant.getRangeId())
                    && state.epoch == grant.getEpoch()
                    && state.authorizedStart == grant.getStart()
                    && state.authorizedEnd == grant.getEnd();
            if (sameInstall) {
                return new Segment(grant.getSceneId(), grant.getSlotId(), grant.getEpoch(),
                        grant.getRangeId(), null, grant.getStart(), grant.getEnd());
            }

            if (command.getExpectedEpoch() == null
                    || command.getExpectedEpoch().longValue() != state.epoch) {
                throw new AegisIdException("stale epoch: expected="
                        + command.getExpectedEpoch() + ", actual=" + state.epoch);
            }
            if (command.getExpectedOldRangeId() == null || command.getExpectedOldEnd() == null) {
                throw new AegisIdException("replacement install requires complete old identity");
            }
            if (!state.rangeId.equals(command.getExpectedOldRangeId())) {
                throw new AegisIdException("old range mismatch: expected="
                        + command.getExpectedOldRangeId() + ", actual=" + state.rangeId);
            }
            if (state.cursor != command.getExpectedOldEnd().longValue()
                    || state.authorizedEnd != command.getExpectedOldEnd().longValue()) {
                throw new AegisIdException("old range is not exhausted: cursor="
                        + state.cursor + ", end=" + state.authorizedEnd);
            }
            if (grant.getStart() != command.getExpectedOldEnd().longValue()) {
                throw new AegisIdException("new range must start at old authorized end");
            }
            if (grant.getEpoch() < state.epoch) {
                throw new AegisIdException("new epoch must not decrease");
            }
            states.put(slotKey, new State(grant, command.getRouteVersion()));
            return new Segment(grant.getSceneId(), grant.getSlotId(), grant.getEpoch(),
                    grant.getRangeId(), null, grant.getStart(), grant.getEnd());
        }
    }

    @Override
    public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                            String allocId, int size, String requestFingerprint) {
        if (allocId == null || allocId.trim().isEmpty()) {
            throw new AegisIdException("allocId must not be empty");
        }
        if (size <= 0) {
            throw new AegisIdException("size must be positive: " + size);
        }
        synchronized (lock) {
            Segment existing = allocations.get(allocId);
            if (existing != null) {
                if (!sameIdentity(existing, sceneId, slotId, epoch, rangeId)
                        || !requestFingerprint.equals(fingerprints.get(allocId))) {
                    throw new AegisIdException("allocId conflict: " + allocId);
                }
                return existing;
            }

            State state = states.get(slotKey(sceneId, slotId));
            if (state == null) {
                throw new AegisIdException("segment state not installed");
            }
            if (state.epoch != epoch) {
                throw new AegisIdException("stale epoch: expected=" + epoch
                        + ", actual=" + state.epoch);
            }
            if (!state.rangeId.equals(rangeId)) {
                throw new AegisIdException("range mismatch: expected=" + rangeId
                        + ", actual=" + state.rangeId);
            }
            long start = state.cursor;
            long end = start + size;
            if (end < start || end > state.authorizedEnd) {
                throw new AegisIdException("allocation exceeds authorized range");
            }
            Segment segment = new Segment(sceneId, slotId, epoch, rangeId,
                    allocId, start, end);
            allocations.put(allocId, segment);
            fingerprints.put(allocId, requestFingerprint);
            state.cursor = end;
            return segment;
        }
    }

    @Override
    public Segment get(String sceneId, int slotId, String allocId) {
        Segment segment = allocations.get(allocId);
        if (segment == null || !sameIdentity(segment, sceneId, slotId,
                segment.getEpoch(), segment.getRangeId())) {
            return null;
        }
        return segment;
    }

    @Override
    public SegmentState getState(String sceneId, int slotId) {
        synchronized (lock) {
            State state = states.get(slotKey(sceneId, slotId));
            if (state == null) {
                return null;
            }
            return new SegmentState(sceneId, slotId, state.epoch, state.routeVersion,
                    state.rangeId, state.authorizedStart, state.authorizedEnd, state.cursor);
        }
    }

    private static boolean sameIdentity(Segment segment, String sceneId, int slotId,
                                        long epoch, String rangeId) {
        return segment.getSceneId().equals(sceneId)
                && segment.getSlotId() == slotId
                && segment.getEpoch() == epoch
                && segment.getRangeId().equals(rangeId);
    }

    private static String slotKey(String sceneId, int slotId) {
        return sceneId + "#" + slotId;
    }

    private static final class State {
        private final long epoch;
        private final long routeVersion;
        private final String rangeId;
        private final long authorizedStart;
        private final long authorizedEnd;
        private long cursor;

        private State(RangeGrant grant, long routeVersion) {
            this.epoch = grant.getEpoch();
            this.routeVersion = routeVersion;
            this.rangeId = grant.getRangeId();
            this.authorizedStart = grant.getStart();
            this.authorizedEnd = grant.getEnd();
            this.cursor = grant.getStart();
        }
    }
}
