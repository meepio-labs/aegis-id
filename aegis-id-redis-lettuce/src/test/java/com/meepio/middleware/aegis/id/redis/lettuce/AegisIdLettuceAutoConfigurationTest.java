package com.meepio.middleware.aegis.id.redis.lettuce;

import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.junit.Test;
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
 * Lettuce 适配器自动装配测试。
 *
 * <p>目标是验证 {@code aegis.id.redis.client=lettuce} 时的 Bean 选择规则：
 * 默认适配器只在宿主没有自定义 {@link RedisScriptExecutor} 时创建；
 * 宿主提供 {@link RedisCommands} 时优先复用该命令接口。</p>
 */
public class AegisIdLettuceAutoConfigurationTest {

    /**
     * 最小属性绑定配置。
     *
     * <p>Lettuce 适配器在完整应用中位于主自动配置之前；单独测试时由该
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

    /**
     * Sentinel 拓扑缺少 master 时，应在创建 Lettuce 客户端前失败。
     */
    @Test
    public void shouldRejectSentinelWithoutMasterBeforeCreatingClient() {
        new ApplicationContextRunner()
                .withPropertyValues(
                        "aegis.id.backend=MYBATIS_REDIS",
                        "aegis.id.redis.client=lettuce",
                        "aegis.id.redis.topology=sentinel",
                        "aegis.id.redis.nodes[0]=sentinel-1:26379")
                .withConfiguration(UserConfigurations.of(
                        PropertiesConfiguration.class,
                        AegisIdLettuceAutoConfiguration.class))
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
