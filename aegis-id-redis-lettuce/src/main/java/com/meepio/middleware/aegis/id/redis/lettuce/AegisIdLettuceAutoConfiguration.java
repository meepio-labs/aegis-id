package com.meepio.middleware.aegis.id.redis.lettuce;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;

import java.time.Duration;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Lettuce 适配器自动装配。
 *
 * <p>启用条件：classpath 存在 Lettuce、后端为 MYBATIS_REDIS，且
 * {@code aegis.id.redis.client=lettuce}。装配顺序放在主自动配置之前，
 * 确保主配置创建 SegmentAllocator 前已经存在执行器。</p>
 */
@Configuration
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass(RedisClient.class)
@ConditionalOnProperty(prefix = "aegis.id", name = "backend",
        havingValue = "MYBATIS_REDIS")
public class AegisIdLettuceAutoConfiguration {

    /**
     * 创建 Lettuce RedisClient。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 校验 Redis 配置
     * 2. 构造 RedisURI：host、port、database、read timeout、password
     * 3. RedisClient.create(uri)
     * 4. 容器关闭时 shutdown，释放 Netty 资源
     * </pre>
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    @ConditionalOnMissingBean({RedisClient.class, StatefulRedisConnection.class,
            RedisCommands.class, RedisScriptExecutor.class})
    public RedisClient aegisIdLettuceClient(AegisIdProperties properties) {
        AegisIdProperties.Redis redis = properties.getRedis();
        redis.validate();

        RedisURI.Builder builder = RedisURI.Builder
                .redis(redis.getHost(), redis.getPort())
                .withDatabase(redis.getDatabase())
                .withTimeout(Duration.ofMillis(redis.getReadTimeoutMillis()));
        if (redis.getPassword() != null && !redis.getPassword().trim().isEmpty()) {
            builder.withPassword(redis.getPassword());
        }
        return RedisClient.create(builder.build());
    }

    /**
     * 创建默认同步连接。
     *
     * <p>若宿主已经提供 RedisCommands，则不再额外创建连接。</p>
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    @ConditionalOnMissingBean({StatefulRedisConnection.class, RedisCommands.class,
            RedisScriptExecutor.class})
    public StatefulRedisConnection<String, String> aegisIdLettuceConnection(
            ObjectProvider<RedisClient> clientProvider) {
        return clientProvider.getObject().connect();
    }

    /**
     * 包装 Lettuce 命令对象。
     *
     * <p>优先复用宿主 RedisCommands；否则使用自动创建的连接。自定义
     * RedisScriptExecutor Bean 优先生效。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    @ConditionalOnMissingBean(RedisScriptExecutor.class)
    public RedisScriptExecutor redisScriptExecutor(
            ObjectProvider<RedisCommands<String, String>> commandsProvider,
            ObjectProvider<StatefulRedisConnection<String, String>> connectionProvider) {
        RedisCommands<String, String> commands = commandsProvider.getIfAvailable();
        if (commands != null) {
            return new LettuceRedisScriptExecutor(commands);
        }
        return new LettuceRedisScriptExecutor(
                connectionProvider.getObject().sync());
    }
}
