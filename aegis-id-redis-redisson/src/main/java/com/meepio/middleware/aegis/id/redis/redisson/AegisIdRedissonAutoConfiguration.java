package com.meepio.middleware.aegis.id.redis.redisson;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.api.RScript;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 适配器自动装配。
 *
 * <p>启用条件：classpath 存在 Redisson、后端为 MYBATIS_REDIS，且
 * {@code aegis.id.redis.client=redisson}。装配顺序放在主自动配置之前，
 * 确保主配置创建 SegmentAllocator 前已经存在执行器。</p>
 */
@Configuration
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass(Redisson.class)
@ConditionalOnProperty(prefix = "aegis.id", name = "backend",
        havingValue = "MYBATIS_REDIS")
public class AegisIdRedissonAutoConfiguration {

    /**
     * 创建默认 Redisson 客户端。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 校验 Redis 配置
     * 2. useSingleServer 配置地址、database、超时和连接池
     * 3. 可选设置密码
     * 4. Redisson.create(config)
     * 5. 容器关闭时 shutdown
     * </pre>
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "redisson")
    @ConditionalOnMissingBean({RedissonClient.class, RScript.class,
            RedisScriptExecutor.class})
    public RedissonClient aegisIdRedissonClient(AegisIdProperties properties) {
        AegisIdProperties.Redis redis = properties.getRedis();
        redis.validate();

        Config config = new Config();
        SingleServerConfig single = config.useSingleServer()
                .setAddress("redis://" + redis.getHost() + ":" + redis.getPort())
                .setDatabase(redis.getDatabase())
                .setConnectTimeout(redis.getConnectTimeoutMillis())
                .setTimeout(redis.getReadTimeoutMillis())
                .setConnectionPoolSize(redis.getPool().getMaxTotal())
                .setConnectionMinimumIdleSize(redis.getPool().getMinIdle());
        if (redis.getPassword() != null && !redis.getPassword().trim().isEmpty()) {
            single.setPassword(redis.getPassword());
        }
        return Redisson.create(config);
    }

    /**
     * 包装 Redisson RScript。
     *
     * <p>优先复用宿主 RScript；否则从 RedissonClient 获取。自定义
     * RedisScriptExecutor Bean 优先生效。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "redisson")
    @ConditionalOnMissingBean(RedisScriptExecutor.class)
    public RedisScriptExecutor redisScriptExecutor(
            ObjectProvider<RScript> scriptProvider,
            ObjectProvider<RedissonClient> clientProvider) {
        RScript script = scriptProvider.getIfAvailable();
        if (script == null) {
            script = clientProvider.getObject().getScript();
        }
        return new RedissonRedisScriptExecutor(script);
    }
}
