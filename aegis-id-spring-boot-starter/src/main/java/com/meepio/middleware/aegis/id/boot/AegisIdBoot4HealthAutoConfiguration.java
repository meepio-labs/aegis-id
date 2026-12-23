package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot 4 健康检查自动装配。
 *
 * <p>Boot 4 将健康 API 拆到 {@code spring-boot-health}，包名从
 * {@code org.springframework.boot.actuate.health} 调整为
 * {@code org.springframework.boot.health.contributor}。因此健康检查需要
 * 两套自动装配：</p>
 *
 * <ul>
 *   <li>Boot 2 / Boot 3：{@link AegisIdHealthAutoConfiguration}</li>
 *   <li>Boot 4：本配置</li>
 * </ul>
 *
 * <p>两个配置通过 {@code ConditionalOnClass} 互斥。宿主未引入健康模块时，
 * 两边都不会创建 Bean；健康检查仍然是只读探针，绝不调用 {@code nextId}。</p>
 */
@Configuration(proxyBeanMethods = false)
@AutoConfigureAfter({AegisIdAutoConfiguration.class,
        AegisIdHealthAutoConfiguration.class})
@ConditionalOnClass(HealthIndicator.class)
public class AegisIdBoot4HealthAutoConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.health", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public HealthIndicator aegisIdHealthIndicator(AegisIdService service,
            AegisIdSettings settings, AegisIdProperties properties,
            ObjectProvider<SegmentAllocator> allocatorProvider) {
        AegisIdProperties.Health health = properties.getHealth();
        health.validate();
        return new AegisIdBoot4HealthIndicator(service, settings, health,
                allocatorProvider);
    }
}
