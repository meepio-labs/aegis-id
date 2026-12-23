package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

/**
 * Jedis 适配器自动装配。
 *
 * <p>启用条件：classpath 存在 Jedis、后端为 MYBATIS_REDIS，且
 * {@code aegis.id.redis.client=jedis}。装配顺序放在主自动配置之前，
 * 确保主配置创建 SegmentAllocator 前已经存在执行器。</p>
 */
@Configuration
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass(JedisPool.class)
@ConditionalOnProperty(prefix = "aegis.id", name = "backend",
        havingValue = "MYBATIS_REDIS")
public class AegisIdJedisAutoConfiguration {

    /**
     * 创建默认 Jedis 连接池。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 校验 host / port / database / timeout / pool 边界
     * 2. 配置 commons-pool 的 maxTotal / maxIdle / minIdle
     * 3. 配置 Jedis 的连接超时、读超时、密码和 database
     * 4. 返回 JedisPool，容器关闭时自动 close
     * </pre>
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "jedis")
    @ConditionalOnMissingBean({JedisPool.class, RedisScriptExecutor.class})
    public JedisPool aegisIdJedisPool(AegisIdProperties properties) {
        AegisIdProperties.Redis redis = properties.getRedis();
        redis.validate();

        GenericObjectPoolConfig<Jedis> poolConfig = new GenericObjectPoolConfig<Jedis>();
        poolConfig.setMaxTotal(redis.getPool().getMaxTotal());
        poolConfig.setMaxIdle(redis.getPool().getMaxIdle());
        poolConfig.setMinIdle(redis.getPool().getMinIdle());

        DefaultJedisClientConfig.Builder clientConfig =
                DefaultJedisClientConfig.builder()
                        .connectionTimeoutMillis(redis.getConnectTimeoutMillis())
                        .socketTimeoutMillis(redis.getReadTimeoutMillis())
                        .database(redis.getDatabase());
        if (redis.getPassword() != null && !redis.getPassword().trim().isEmpty()) {
            clientConfig.password(redis.getPassword());
        }

        return new JedisPool(poolConfig,
                new HostAndPort(redis.getHost(), redis.getPort()),
                clientConfig.build());
    }

    /**
     * 把 JedisPool 包装为 Aegis ID 脚本执行器。
     *
     * <p>宿主应用如果自定义 RedisScriptExecutor，本 Bean 不创建。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "jedis")
    @ConditionalOnMissingBean(RedisScriptExecutor.class)
    public RedisScriptExecutor redisScriptExecutor(JedisPool jedisPool) {
        return new JedisRedisScriptExecutor(jedisPool);
    }
}
