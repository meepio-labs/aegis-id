package com.meepio.middleware.aegis.id.redis.lettuce;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.sync.RedisScriptingCommands;

import java.util.List;
import java.util.Objects;

/**
 * 基于 Lettuce 同步脚本命令的 Redis Lua 执行器。
 *
 * <p>Lettuce 的单条连接天然支持并发命令排队，本适配器不额外加锁。
 * 若宿主应用使用异步或 Reactive 命令对象，请保持连接隔离，避免共享
 * 非线程安全的命令接口。</p>
 *
 * <p>执行流程：</p>
 * <pre>
 * eval(script, keys, args)
 *   1. 校验脚本与参数
 *   2. 调用 RedisCommands.eval(..., MULTI, keys, args)
 *   3. 返回 Redis 原始 List
 * </pre>
 */
public final class LettuceRedisScriptExecutor implements RedisScriptExecutor {
    /**
     * Lettuce 同步脚本命令接口。
     *
     * <p>单机 / Sentinel 来自 StatefulRedisConnection.sync()；Cluster 来自
     * StatefulRedisClusterConnection.sync()。使用共同接口可以保持执行器
     * 不感知拓扑。</p>
     */
    private final RedisScriptingCommands<String, String> commands;

    public LettuceRedisScriptExecutor(
            RedisScriptingCommands<String, String> commands) {
        this.commands = Objects.requireNonNull(commands,
                "lettuce commands must not be null");
    }

    @Override
    public List<?> eval(String script, List<String> keys, List<String> args) {
        validate(script, keys, args);
        try {
            // Lettuce 使用 MULTI 输出类型，返回 List<Object>。
            // 64 位数字由 Redis 以字符串返回，不经过 double 转换。
            return commands.eval(script, ScriptOutputType.MULTI,
                    keys.toArray(new String[0]), args.toArray(new String[0]));
        } catch (RuntimeException e) {
            throw new AegisIdException("lettuce eval failed: " + e.getMessage(), e);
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
}
