package com.meepio.middleware.aegis.id.server.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.registry.ServiceRegistryClient;
import com.meepio.middleware.aegis.id.server.registry.AegisIdServerRegistryLifecycle;
import com.meepio.middleware.aegis.id.server.web.AegisIdServerController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Aegis ID REMOTE 服务自动装配。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>宿主必须已有 {@link AegisIdService}，本模块不自行创建权威状态；</li>
 *   <li>显式开启 server 后创建数据面 Controller；</li>
 *   <li>显式开启 registry 且提供 {@link ServiceRegistryClient} 时创建注册生命周期。</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AegisIdServerProperties.class)
@ConditionalOnBean(AegisIdService.class)
public class AegisIdServerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "aegis.id.server", name = "enabled",
            havingValue = "true")
    public AegisIdServerController aegisIdServerController(
            AegisIdService service,
            AegisIdServerProperties properties) {
        properties.validateForEnabled();
        return new AegisIdServerController(service, properties);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ServiceRegistryClient.class)
    @ConditionalOnProperty(prefix = "aegis.id.server.registry", name = "enabled",
            havingValue = "true")
    public AegisIdServerRegistryLifecycle aegisIdServerRegistryLifecycle(
            ServiceRegistryClient client,
            AegisIdServerProperties properties) {
        properties.validateForEnabled();
        return new AegisIdServerRegistryLifecycle(client, properties.getRegistry());
    }
}
