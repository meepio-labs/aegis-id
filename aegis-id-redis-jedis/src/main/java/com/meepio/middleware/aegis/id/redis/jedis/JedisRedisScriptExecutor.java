package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.exceptions.JedisException;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 基于 Jedis 连接池的 Redis Lua 执行器。
 *
 * <p>该适配器只负责把 Aegis ID 的脚本、key 和参数原样交给 Redis，
 * 不改写脚本、不调整 key 顺序、不在本地推进任何游标。正确性仍由
 * Redis 端 Lua 脚本的原子校验和 DB 授权边界保证。</p>
 *
 * <p>执行流程：</p>
 * <pre>
 * eval(script, keys, args)
 *   1. 从 JedisPool 借出一条连接
 *   2. 调用 Jedis.eval(script, keys, args)
 *   3. 将 Redis 返回规整为 List
 *   4. finally 归还连接
 * </pre>
 */
public final class JedisRedisScriptExecutor implements RedisScriptExecutor {
    /** Jedis 连接池；由自动装配或宿主应用提供。 */
    private final JedisPool pool;

    public JedisRedisScriptExecutor(JedisPool pool) {
        this.pool = Objects.requireNonNull(pool, "jedis pool must not be null");
    }

    @Override
    public List<?> eval(String script, List<String> keys, List<String> args) {
        validate(script, keys, args);
        Jedis jedis = null;
        try {
            // 第 1 步：从连接池借出连接；异常时 Jedis 会标记 broken 连接。
            jedis = pool.getResource();
            // 第 2 步：原样透传脚本、key、参数，禁止在适配器改写幂等语义。
            Object result = jedis.eval(script, keys, args);
            // 第 3 步：Lua 可能返回单值或数组；统一为 List 供上层解析。
            return normalize(result);
        } catch (JedisException e) {
            throw new AegisIdException("jedis eval failed: " + e.getMessage(), e);
        } finally {
            // 第 4 步：无论成功失败都归还连接，避免连接池泄漏。
            if (jedis != null) {
                jedis.close();
            }
        }
    }

    private void validate(String script, List<String> keys, List<String> args) {
        if (script == null || script.trim().isEmpty()) {
            throw new AegisIdException("redis script must not be empty");
        }
        if (keys == null || args == null) {
            throw new AegisIdException("redis keys and args must not be null");
        }
    }

    private List<?> normalize(Object result) {
        if (result == null) {
            return null;
        }
        if (result instanceof List) {
            return (List<?>) result;
        }
        return Collections.singletonList(result);
    }
}
