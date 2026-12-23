package com.meepio.middleware.aegis.id.core.segment;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;

/** 基于原子存储的标准拆段器。 */
public final class DefaultSegmentAllocator implements SegmentAllocator {
    private final AtomicSegmentStore store;

    public DefaultSegmentAllocator(AtomicSegmentStore store) {
        if (store == null) {
            throw new AegisIdException("store must not be null");
        }
        this.store = store;
    }

    @Override
    public Segment install(InstallSegmentCommand command) {
        return store.install(command);
    }

    @Override
    public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                            String allocId, int size, String requestFingerprint) {
        return store.allocate(sceneId, slotId, epoch, rangeId, allocId,
                size, requestFingerprint);
    }

    @Override
    public Segment getAllocation(String sceneId, int slotId, String allocId) {
        return store.get(sceneId, slotId, allocId);
    }

    @Override
    public SegmentState getState(String sceneId, int slotId) {
        return store.getState(sceneId, slotId);
    }
}
