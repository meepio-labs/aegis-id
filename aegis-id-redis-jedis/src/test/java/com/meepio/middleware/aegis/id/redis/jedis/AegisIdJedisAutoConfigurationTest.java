package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import org.junit.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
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
     * 最小属性绑定配置。
     *
     * <p>适配器自动配置在完整 Spring Boot 应用中位于主自动配置之前，
     * {@code AegisIdProperties} 由主配置注册。单独测试适配器时补上这个
     * Bean，并把测试 Environment 中的 {@code aegis.id.*} 绑定到对象，
     * 使测试能验证“validate 在 JedisCluster 构造前执行”。</p>
     */
    @Configuration
    static class PropertiesConfiguration {

        @Bean
        AegisIdProperties aegisIdProperties(ConfigurableEnvironment environment) {
            return Binder.get(environment)
                    .bind("aegis.id", Bindable.of(AegisIdProperties.class))
                    .orElseGet(AegisIdProperties::new);
        }
    }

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

    /**
     * Cluster 拓扑缺少 nodes 时，应在创建 JedisCluster 前失败。
     */
    @Test
    public void shouldRejectClusterWithoutNodesBeforeCreatingClient() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=jedis",
                        "aegis.id.redis.topology=cluster")
                .withConfiguration(UserConfigurations.of(
                        PropertiesConfiguration.class,
                        AegisIdJedisAutoConfiguration.class))
                .run(context -> assertTrue(
                        "expected IllegalArgumentException but was "
                                + context.getStartupFailure(),
                        hasIllegalArgumentException(context.getStartupFailure())));
    }

    /**
     * 沿异常链查找配置校验异常。
     *
     * <p>Spring 创建 Bean 时会把工厂方法抛出的 IllegalArgumentException
     * 包装为 BeanCreationException；测试必须检查根因，不能只看最外层。</p>
     */
    private static boolean hasIllegalArgumentException(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof IllegalArgumentException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
