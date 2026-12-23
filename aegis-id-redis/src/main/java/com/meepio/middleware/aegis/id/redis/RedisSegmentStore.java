package com.meepio.middleware.aegis.id.redis;


import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.segment.AtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 通过 Redis Lua 实现的原子号段存储。
 *
 * <p>该类只负责协议参数编排和结果解析，不实现业务补偿。所有正确性判断都在
 * Lua 脚本内完成，保证以下动作不可分割：</p>
 *
 * <pre>
 * install: 身份校验 → 首装/替换分支 → 写 state
 * allocate: alloc_id 幂等 → epoch/range 校验 → 计算新 end → 写 alloc + 推进 cursor
 * </pre>
 */
public final class RedisSegmentStore implements AtomicSegmentStore {
    /** Redis 客户端抽象；适配器必须原样执行脚本，不能改写参数或结果。 */
    private final RedisScriptExecutor executor;

    public RedisSegmentStore(RedisScriptExecutor executor) {
        if (executor == null) {
            throw new AegisIdException("executor must not be null");
        }
        this.executor = executor;
    }

    @Override
    public Segment install(InstallSegmentCommand command) {
        if (command == null || command.getGrant() == null) {
            throw new AegisIdException("install command must not be null");
        }
        RangeGrant grant = command.getGrant();
        // stateKey 是唯一可写游标；keys[1] 与 allocKey 必须带同一 hash tag。
        List<String> keys = Arrays.asList(RedisKeys.stateKey(grant.getSceneId(),
                grant.getSlotId()));
        // 参数顺序必须与 RedisScripts.INSTALL 保持一致：
        // scene, slot, epoch, routeVersion, rangeId, start, end,
        // expectedEpoch, expectedOldRangeId, expectedOldEnd, now。
        // 空字符串表示首装，不携带旧状态。
        List<String> args = Arrays.asList(
                grant.getSceneId(),
                String.valueOf(grant.getSlotId()),
                String.valueOf(grant.getEpoch()),
                String.valueOf(command.getRouteVersion()),
                grant.getRangeId(),
                String.valueOf(grant.getStart()),
                String.valueOf(grant.getEnd()),
                command.getExpectedEpoch() == null ? "" : String.valueOf(command.getExpectedEpoch()),
                command.getExpectedOldRangeId() == null ? "" : command.getExpectedOldRangeId(),
                command.getExpectedOldEnd() == null ? "" : String.valueOf(command.getExpectedOldEnd()),
                String.valueOf(System.currentTimeMillis()));
        // Lua 脚本返回 OK/ERR。ERR 携带具体错误码，由 requireOk 转成异常。
        List<?> result = executor.eval(RedisScripts.INSTALL, keys, args);
        requireOk(result, 8);
        return segment(result, 1);
    }

    @Override
    public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                            String allocId, int size, String requestFingerprint) {
        // 两个 key 必须落在同一 Redis Cluster slot：
        // stateKey 保存当前游标，allocKey 保存该 alloc_id 的幂等结果。
        List<String> keys = Arrays.asList(
                RedisKeys.stateKey(sceneId, slotId),
                RedisKeys.allocKey(sceneId, slotId, allocId));
        List<String> args = Arrays.asList(
                sceneId, String.valueOf(slotId), String.valueOf(epoch), rangeId,
                allocId, String.valueOf(size), requestFingerprint,
                String.valueOf(System.currentTimeMillis()));
        // 脚本先查 allocKey，再做 epoch/range/边界校验，最后原子推进 state.cursor。
        List<?> result = executor.eval(RedisScripts.ALLOCATE, keys, args);
        requireOk(result, 8);
        return segment(result, 1);
    }

    @Override
    public Segment get(String sceneId, int slotId, String allocId) {
        // 只读恢复路径：MISS 表示未拆出；OK 表示可返回原区间。
        List<String> keys = Arrays.asList(RedisKeys.allocKey(sceneId, slotId, allocId));
        List<?> result = executor.eval(RedisScripts.GET_ALLOCATION, keys,
                new ArrayList<String>());
        if ("MISS".equals(text(result.get(0)))) {
            return null;
        }
        requireOk(result, 8);
        return segment(result, 1);
    }

    @Override
    public SegmentState getState(String sceneId, int slotId) {
        // 对账只读取 stateKey，不修改 cursor，也不触发任何补偿动作。
        List<String> keys = Arrays.asList(RedisKeys.stateKey(sceneId, slotId));
        List<?> result = executor.eval(RedisScripts.GET_STATE, keys,
                new ArrayList<String>());
        if ("MISS".equals(text(result.get(0)))) {
            return null;
        }
        requireOk(result, 9);
        // 所有 64 位字段都必须按字符串从 Redis 返回，Java 侧使用
        // Long.parseLong 精确解析，禁止经过 double。
        return new SegmentState(
                text(result.get(1)),
                Integer.parseInt(text(result.get(2))),
                Long.parseLong(text(result.get(3))),
                Long.parseLong(text(result.get(4))),
                text(result.get(5)),
                Long.parseLong(text(result.get(6))),
                Long.parseLong(text(result.get(7))),
                Long.parseLong(text(result.get(8))));
    }

    private static Segment segment(List<?> values, int offset) {
        // 脚本把 64 位边界按字符串返回，Java 侧再用 Long.parseLong 精确解析。
        // 适配器不能把中间结果转换成 double。
        String sceneId = text(values.get(offset));
        int slotId = Integer.parseInt(text(values.get(offset + 1)));
        long epoch = Long.parseLong(text(values.get(offset + 2)));
        String rangeId = text(values.get(offset + 3));
        String allocId = text(values.get(offset + 4));
        long start = Long.parseLong(text(values.get(offset + 5)));
        long end = Long.parseLong(text(values.get(offset + 6)));
        return new Segment(sceneId, slotId, epoch, rangeId,
                allocId.isEmpty() ? null : allocId, start, end);
    }

    private static void requireOk(List<?> result, int expectedSize) {
        if (result == null || result.isEmpty()) {
            throw new AegisIdException("empty redis script result");
        }
        String status = text(result.get(0));
        if ("ERR".equals(status)) {
            String code = result.size() > 1 ? text(result.get(1)) : "UNKNOWN";
            throw new AegisIdException("redis script rejected: " + code);
        }
        if (!"OK".equals(status)) {
            throw new AegisIdException("invalid redis script status: " + status);
        }
        if (result.size() < expectedSize) {
            throw new AegisIdException("invalid redis script result size: " + result.size());
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value);
    }
}
