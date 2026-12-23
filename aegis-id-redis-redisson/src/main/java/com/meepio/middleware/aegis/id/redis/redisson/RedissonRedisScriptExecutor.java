package com.meepio.middleware.aegis.id.redis.redisson;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.redisson.api.RScript;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 基于 Redisson RScript 的 Redis Lua 执行器。
 *
 * <p>Redisson 自带连接池和命令重试。这里仍然不做本地状态推进，
 * 只把脚本、keys、args 原样交给 Redis，保证幂等逻辑完全由 Lua 决定。</p>
 *
 * <p>执行流程：</p>
 * <pre>
 * eval(script, keys, args)
 *   1. 校验脚本与参数
 *   2. RScript.eval(READ_WRITE, script, MULTI, keys, args)
 *   3. 返回 Redis 原始 List
 * </pre>
 */
public final class RedissonRedisScriptExecutor implements RedisScriptExecutor {
    /** Redisson 脚本执行接口。 */
    private final RScript script;

    public RedissonRedisScriptExecutor(RScript script) {
        this.script = Objects.requireNonNull(script,
                "redisson script must not be null");
    }

    @Override
    public List<?> eval(String luaScript, List<String> keys, List<String> args) {
        validate(luaScript, keys, args);
        try {
            // READ_WRITE 表示脚本可能修改 Redis 状态；MULTI 返回 List。
            // Redisson 的 keys 形参类型是 List<Object>，这里显式复制一次，
            // 避免 List<String> 与 List<Object> 的泛型不兼容问题。
            List<Object> redisKeys = new ArrayList<Object>(keys);
            return script.eval(RScript.Mode.READ_WRITE, luaScript,
                    RScript.ReturnType.MULTI, redisKeys, args.toArray());
        } catch (RuntimeException e) {
            throw new AegisIdException("redisson eval failed: " + e.getMessage(), e);
        }
    }

    private void validate(String luaScript, List<String> keys, List<String> args) {
        if (luaScript == null || luaScript.trim().isEmpty()) {
            throw new AegisIdException("redis script must not be empty");
        }
        if (keys == null || args == null) {
            throw new AegisIdException("redis keys and args must not be null");
        }
    }
}
