package com.meepio.middleware.aegis.id.server.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.registry.ServiceRegistryClient;
import com.meepio.middleware.aegis.id.server.registry.AegisIdServerRegistryLifecycle;
import com.meepio.middleware.aegis.id.server.web.AegisIdServerController;
import com.meepio.middleware.aegis.id.server.web.AegisIdServerProbeController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.ObjectProvider;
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

    /**
     * 注册内置 K8s 探针。
     *
     * <p>探针不依赖数据面开关：即使临时关闭业务数据面 API，运维仍需要能判断
     * 进程存活，并在配置 health target 后通过 readiness 摘流量。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    public AegisIdServerProbeController aegisIdServerProbeController(
            AegisIdService service,
            ObjectProvider<AegisIdProperties> propertiesProvider) {
        // 单独导入 server 自动配置的测试或宿主可以不启用 starter 主配置；
        // 这里使用默认配置，只影响未显式配置 health target 的探测行为。
        AegisIdProperties properties = propertiesProvider.getIfAvailable();
        if (properties == null) {
            properties = new AegisIdProperties();
        }
        return new AegisIdServerProbeController(service, properties);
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
