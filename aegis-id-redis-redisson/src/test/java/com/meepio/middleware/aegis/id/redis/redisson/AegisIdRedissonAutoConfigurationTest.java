package com.meepio.middleware.aegis.id.redis.redisson;

import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.junit.Test;
import org.redisson.api.RedissonClient;
import org.redisson.api.RScript;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Redisson 适配器自动装配测试。
 *
 * <p>目标是验证 {@code aegis.id.redis.client=redisson} 时的 Bean 选择规则：
 * 默认适配器只在宿主没有自定义 {@link RedisScriptExecutor} 时创建；
 * 宿主提供 {@link RScript} 时优先复用该脚本接口。</p>
 */
public class AegisIdRedissonAutoConfigurationTest {

    /**
     * 宿主提供 RScript 时，应直接包装该脚本接口，不再创建默认 Redisson 客户端。
     */
    @Test
    public void shouldWrapHostRScript() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=redisson")
                .withConfiguration(UserConfigurations.of(
                        AegisIdRedissonAutoConfiguration.class))
                .withBean("rScript", RScript.class, () -> mock(RScript.class))
                .run(context -> {
                    assertEquals(1,
                            context.getBeanNamesForType(RScript.class).length);
                    assertEquals(1,
                            context.getBeanNamesForType(RedisScriptExecutor.class).length);
                    assertTrue(context.getBean(RedisScriptExecutor.class)
                            instanceof RedissonRedisScriptExecutor);
                    assertEquals(0,
                            context.getBeanNamesForType(RedissonClient.class).length);
                });
    }

    /**
     * 宿主提供自定义 RedisScriptExecutor 时，默认 Redisson 执行器和客户端都不创建。
     */
    @Test
    public void shouldPreferHostExecutor() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=redisson")
                .withConfiguration(UserConfigurations.of(
                        AegisIdRedissonAutoConfiguration.class))
                .withBean("redisScriptExecutor", RedisScriptExecutor.class,
                        InMemoryRedisScriptExecutor::new)
                .run(context -> {
                    assertEquals(1,
                            context.getBeanNamesForType(RedisScriptExecutor.class).length);
                    assertTrue(context.getBean(RedisScriptExecutor.class)
                            instanceof InMemoryRedisScriptExecutor);
                    assertEquals(0,
                            context.getBeanNamesForType(RScript.class).length);
                    assertEquals(0,
                            context.getBeanNamesForType(RedissonClient.class).length);
                });
    }
}
