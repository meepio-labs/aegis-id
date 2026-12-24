package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisSentinelPool;
import redis.clients.jedis.UnifiedJedis;
import redis.clients.jedis.exceptions.JedisException;
import redis.clients.jedis.util.Pool;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 基于 Jedis 连接池或 UnifiedJedis 的 Redis Lua 执行器。
 *
 * <p>该适配器只负责把 Aegis ID 的脚本、key 和参数原样交给 Redis，
 * 不改写脚本、不调整 key 顺序、不在本地推进任何游标。正确性仍由
 * Redis 端 Lua 脚本的原子校验和 DB 授权边界保证。</p>
 *
 * <p>执行流程：</p>
 * <pre>
 * eval(script, keys, args)
 *   1. Pool 模式（单机 / Sentinel）：借出 Jedis，执行后归还
 *   2. UnifiedJedis 模式（Cluster）：直接调用客户端内置路由
 *   3. 将 Redis 返回规整为 List
 * </pre>
 */
public final class JedisRedisScriptExecutor implements RedisScriptExecutor {
    /**
     * 连接池资源。
     *
     * <p>单机使用 JedisPool，Sentinel 使用 JedisSentinelPool。该字段非空时
     * 每次调用都会借用并归还一条 Jedis 连接。</p>
     */
    private final Pool<Jedis> pool;

    /**
     * Cluster 客户端。
     *
     * <p>JedisCluster 自带连接池和 slot 路由，不能按 Pool 模式逐条借用。
     * 该字段非空时直接调用 UnifiedJedis.eval。</p>
     */
    private final UnifiedJedis unifiedJedis;

    public JedisRedisScriptExecutor(JedisPool pool) {
        this.pool = castPool(pool);
        this.unifiedJedis = null;
    }

    public JedisRedisScriptExecutor(JedisSentinelPool pool) {
        this.pool = castPool(pool);
        this.unifiedJedis = null;
    }

    public JedisRedisScriptExecutor(UnifiedJedis unifiedJedis) {
        this.pool = null;
        this.unifiedJedis = Objects.requireNonNull(unifiedJedis,
                "unified jedis must not be null");
    }

    @Override
    public List<?> eval(String script, List<String> keys, List<String> args) {
        validate(script, keys, args);
        // Pool 模式：单机 / Sentinel。连接生命周期按次管理，异常连接由
        // Jedis 的 close() 标记 broken 并归还或销毁。
        if (pool != null) {
            Jedis jedis = null;
            try {
                jedis = pool.getResource();
                Object result = jedis.eval(script, keys, args);
                return normalize(result);
            } catch (JedisException e) {
                throw new AegisIdException(
                        "jedis eval failed: " + e.getMessage(), e);
            } finally {
                if (jedis != null) {
                    jedis.close();
                }
            }
        }

        // UnifiedJedis 模式：Cluster。客户端根据 hash tag 路由到目标 slot；
        // stateKey 与 allocKey 共用 {scene#slot}，因此两条 key 会落在同一节点。
        try {
            Object result = unifiedJedis.eval(script, keys, args);
            return normalize(result);
        } catch (JedisException e) {
            throw new AegisIdException(
                    "jedis cluster eval failed: " + e.getMessage(), e);
        }
    }

    /**
     * 将具体连接池归一成 Jedis 的 Pool 抽象。
     *
     * <p>泛型边界只在本适配器内部出现，宿主应用仍可按 JedisPool 或
     * JedisSentinelPool 提供原生 Bean。</p>
     */
    @SuppressWarnings("unchecked")
    private static Pool<Jedis> castPool(Pool<?> pool) {
        return (Pool<Jedis>) Objects.requireNonNull(pool,
                "jedis pool must not be null");
    }

    private static void validate(String script, List<String> keys,
            List<String> args) {
        if (script == null || script.trim().isEmpty()) {
            throw new AegisIdException("redis script must not be empty");
        }
        if (keys == null || args == null) {
            throw new AegisIdException("redis keys and args must not be null");
        }
    }

    private static List<?> normalize(Object result) {
        if (result == null) {
            return null;
        }
        if (result instanceof List) {
            return (List<?>) result;
        }
        return Collections.singletonList(result);
    }
}
