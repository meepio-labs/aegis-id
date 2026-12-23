package com.meepio.middleware.aegis.id.core.segment;

import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;

/**
 * 原子号段存储接口。
 *
 * <p>生产实现应映射为 Redis Lua；内存实现用于协议测试和本地开发。
 * install 与 allocate 的全部校验、状态写入和游标推进必须原子完成。</p>
 */
public interface AtomicSegmentStore {

    Segment install(InstallSegmentCommand command);

    Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                     String allocId, int size, String requestFingerprint);

    Segment get(String sceneId, int slotId, String allocId);

    /**
     * 读取槽级安装状态快照。
     *
     * <p>该方法是只读操作，用于对账和故障判断。返回 null 表示该槽在当前
     * Redis bucket 中尚未安装状态；实现不能用默认值伪造一个状态。</p>
     */
    SegmentState getState(String sceneId, int slotId);
}
