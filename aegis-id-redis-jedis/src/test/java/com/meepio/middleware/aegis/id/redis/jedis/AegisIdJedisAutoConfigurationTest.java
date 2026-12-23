package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.junit.Test;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import redis.clients.jedis.JedisPool;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Jedis 适配器自动装配测试。
 *
 * <p>目标是验证 {@code aegis.id.redis.client=jedis} 时的 Bean 选择规则：
 * 默认适配器只在宿主没有自定义 {@link RedisScriptExecutor} 时创建；
 * 宿主提供 {@link JedisPool} 时优先复用该连接池。</p>
 */
public class AegisIdJedisAutoConfigurationTest {

    /**
     * 宿主提供 JedisPool 时，应直接包装该连接池，不再创建默认连接池。
     */
    @Test
    public void shouldWrapHostJedisPool() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=jedis")
                .withConfiguration(UserConfigurations.of(
                        AegisIdJedisAutoConfiguration.class))
                .withBean("jedisPool", JedisPool.class,
                        () -> mock(JedisPool.class))
                .run(context -> {
                    assertEquals(1,
                            context.getBeanNamesForType(JedisPool.class).length);
                    assertEquals(1,
                            context.getBeanNamesForType(RedisScriptExecutor.class).length);
                    assertTrue(context.getBean(RedisScriptExecutor.class)
                            instanceof JedisRedisScriptExecutor);
                });
    }

    /**
     * 宿主提供自定义 RedisScriptExecutor 时，默认 Jedis 执行器和连接池都不创建。
     */
    @Test
    public void shouldPreferHostExecutor() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=jedis")
                .withConfiguration(UserConfigurations.of(
                        AegisIdJedisAutoConfiguration.class))
                .withBean("redisScriptExecutor", RedisScriptExecutor.class,
                        InMemoryRedisScriptExecutor::new)
                .run(context -> {
                    assertEquals(1,
                            context.getBeanNamesForType(RedisScriptExecutor.class).length);
                    assertTrue(context.getBean(RedisScriptExecutor.class)
                            instanceof InMemoryRedisScriptExecutor);
                    assertEquals(0,
                            context.getBeanNamesForType(JedisPool.class).length);
                });
    }
}
