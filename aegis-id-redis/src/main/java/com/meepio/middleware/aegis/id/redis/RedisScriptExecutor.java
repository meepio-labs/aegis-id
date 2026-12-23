package com.meepio.middleware.aegis.id.redis;

import java.util.List;

/** Redis Lua 执行抽象，可由 Jedis / Lettuce 适配器实现。 */
public interface RedisScriptExecutor {
    List<?> eval(String script, List<String> keys, List<String> args);
}