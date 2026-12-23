package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Actuator 健康检查自动装配。
 *
 * <p>该配置独立于核心装配，只有宿主应用引入 spring-boot-actuator 时才会
 * 生效。健康检查保持只读语义，不通过发号来探测服务可用性。</p>
 */
@Configuration(proxyBeanMethods = false)
@AutoConfigureAfter(AegisIdAutoConfiguration.class)
@ConditionalOnClass(HealthIndicator.class)
@ConditionalOnMissingClass("org.springframework.boot.health.contributor.HealthIndicator")
public class AegisIdHealthAutoConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.health", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public HealthIndicator aegisIdHealthIndicator(AegisIdService service,
            AegisIdSettings settings, AegisIdProperties properties,
            ObjectProvider<SegmentAllocator> allocatorProvider) {
        AegisIdProperties.Health health = properties.getHealth();
        health.validate();
        return new AegisIdHealthIndicator(service, settings, health,
                allocatorProvider);
    }
}
