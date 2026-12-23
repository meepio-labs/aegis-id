package com.meepio.middleware.aegis.id.core.segment;

import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;

/** Redis 拆段层接口。 */
public interface SegmentAllocator {

    Segment install(InstallSegmentCommand command);

    Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                     String allocId, int size, String requestFingerprint);

    Segment getAllocation(String sceneId, int slotId, String allocId);

    /** 读取 Redis 槽级状态快照，供对账和故障检测使用。 */
    SegmentState getState(String sceneId, int slotId);
}
