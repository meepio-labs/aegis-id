package com.meepio.middleware.aegis.id.redis.lettuce;

import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.junit.Test;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Lettuce 适配器自动装配测试。
 *
 * <p>目标是验证 {@code aegis.id.redis.client=lettuce} 时的 Bean 选择规则：
 * 默认适配器只在宿主没有自定义 {@link RedisScriptExecutor} 时创建；
 * 宿主提供 {@link RedisCommands} 时优先复用该命令接口。</p>
 */
public class AegisIdLettuceAutoConfigurationTest {

    /**
     * 宿主提供 RedisCommands 时，应直接包装该命令接口，不再创建默认连接。
     */
    @Test
    @SuppressWarnings("unchecked")
    public void shouldWrapHostRedisCommands() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=lettuce")
                .withConfiguration(UserConfigurations.of(
                        AegisIdLettuceAutoConfiguration.class))
                .withBean("redisCommands", RedisCommands.class,
                        () -> mock(RedisCommands.class))
                .run(context -> {
                    assertEquals(1,
                            context.getBeanNamesForType(RedisCommands.class).length);
                    assertEquals(1,
                            context.getBeanNamesForType(RedisScriptExecutor.class).length);
                    assertTrue(context.getBean(RedisScriptExecutor.class)
                            instanceof LettuceRedisScriptExecutor);
                    assertEquals(0,
                            context.getBeanNamesForType(RedisClient.class).length);
                    assertEquals(0,
                            context.getBeanNamesForType(StatefulRedisConnection.class).length);
                });
    }

    /**
     * 宿主提供自定义 RedisScriptExecutor 时，默认 Lettuce 执行器、连接和客户端都不创建。
     */
    @Test
    public void shouldPreferHostExecutor() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=lettuce")
                .withConfiguration(UserConfigurations.of(
                        AegisIdLettuceAutoConfiguration.class))
                .withBean("redisScriptExecutor", RedisScriptExecutor.class,
                        InMemoryRedisScriptExecutor::new)
                .run(context -> {
                    assertEquals(1,
                            context.getBeanNamesForType(RedisScriptExecutor.class).length);
                    assertTrue(context.getBean(RedisScriptExecutor.class)
                            instanceof InMemoryRedisScriptExecutor);
                    assertEquals(0,
                            context.getBeanNamesForType(RedisClient.class).length);
                    assertEquals(0,
                            context.getBeanNamesForType(StatefulRedisConnection.class).length);
                    assertEquals(0,
                            context.getBeanNamesForType(RedisCommands.class).length);
                });
    }
}
