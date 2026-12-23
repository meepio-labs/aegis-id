package com.meepio.middleware.aegis.id.redis;

/**
 * Redis Key 生成规则。
 *
 * <p>state 与 alloc 使用同一个槽级 hash tag，保证 Redis Cluster 下两个 key
 * 落在同一个 slot，Lua 脚本才能同时访问并保持原子性。</p>
 */
public final class RedisKeys {
    private RedisKeys() {
    }

    /** 槽级状态 key，保存 epoch、route_version、range、cursor 和授权红线。 */
    public static String stateKey(String sceneId, int slotId) {
        return "id:seq:{" + sceneId + "#" + slotId + "}:state";
    }

    /** alloc_id 幂等 key，保存该小批的 fingerprint 和 [start,end)。 */
    public static String allocKey(String sceneId, int slotId, String allocId) {
        return "id:seq:{" + sceneId + "#" + slotId + "}:alloc:" + allocId;
    }

    /** 提取槽级 hash tag，便于诊断路由和 Cluster slot 分布。 */
    public static String hashTag(String sceneId, int slotId) {
        return "{" + sceneId + "#" + slotId + "}";
    }
}
