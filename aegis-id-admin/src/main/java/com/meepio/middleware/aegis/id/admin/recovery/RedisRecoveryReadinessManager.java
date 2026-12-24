package com.meepio.middleware.aegis.id.admin.recovery;

/**
 * 新 Redis bucket 恢复就绪 SPI。
 *
 * <p>管理后台不能把请求体中的 {@code redisReady=true} 当作证明，也不能
 * 只检查字符串非空。生产实现必须独立连接目标 Redis 或路由服务，验证：</p>
 * <ul>
 *   <li>目标 bucket 存在且与命令声明一致；</li>
 *   <li>scene / slot / epoch / routeVersion 元数据可用；</li>
 *   <li>写入口健康，且不是旧 DB_ONLY 入口；</li>
 *   <li>探测失败时返回 verified=false，而不是抛出后让会话变成不确定。</li>
 * </ul>
 */
public interface RedisRecoveryReadinessManager {

    /** 独立探测新 Redis bucket 是否已经满足恢复条件。 */
    RedisRecoveryReadinessResult verify(RedisRecoveryReadinessCommand command);
}
