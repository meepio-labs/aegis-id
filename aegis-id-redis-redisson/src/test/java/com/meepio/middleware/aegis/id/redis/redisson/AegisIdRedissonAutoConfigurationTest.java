package com.meepio.middleware.aegis.id.redis.redisson;

import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import org.junit.Test;
import org.redisson.api.RedissonClient;
import org.redisson.api.RScript;
import org.springframework.boot.context.annotation.UserConfigurations;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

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
     * 最小属性绑定配置。
     *
     * <p>Redisson 适配器在完整应用中位于主自动配置之前；单独测试时由该
     * 配置把 Environment 中的 {@code aegis.id.*} 绑定到
     * {@link AegisIdProperties}，从而验证 validate 在客户端构造前执行。</p>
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

    /**
     * Cluster 拓扑缺少 nodes 时，应在创建 Redisson 客户端前失败。
     */
    @Test
    public void shouldRejectClusterWithoutNodesBeforeCreatingClient() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=redisson",
                        "aegis.id.redis.topology=cluster")
                .withConfiguration(UserConfigurations.of(
                        PropertiesConfiguration.class,
                        AegisIdRedissonAutoConfiguration.class))
                .run(context -> assertTrue(context.getStartupFailure()
                        != null && hasIllegalArgumentException(
                                context.getStartupFailure())));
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
