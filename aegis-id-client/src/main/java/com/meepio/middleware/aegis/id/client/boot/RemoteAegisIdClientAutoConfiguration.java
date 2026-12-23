package com.meepio.middleware.aegis.id.client.boot;

import com.meepio.middleware.aegis.id.client.AegisIdClient;
import com.meepio.middleware.aegis.id.client.RemoteAegisIdClient;
import com.meepio.middleware.aegis.id.client.transport.HttpTransport;
import com.meepio.middleware.aegis.id.client.transport.HttpUrlConnectionTransport;
import com.meepio.middleware.aegis.id.registry.RoundRobinServiceEndpointSelector;
import com.meepio.middleware.aegis.id.registry.ServiceEndpointSelector;
import com.meepio.middleware.aegis.id.registry.ServiceRegistryClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * REMOTE 客户端自动装配。
 *
 * <p>装配顺序与边界：</p>
 * <ol>
 *   <li>只有 {@code aegis.id.client.mode=REMOTE} 且
 *       {@code aegis.id.client.remote.enabled=true} 时激活；</li>
 *   <li>宿主应用可提供自定义 {@link ServiceEndpointSelector}，例如带区域亲和、
 *       权重或主动探活的实现；</li>
 *   <li>未提供选择器时，基于已有 {@link ServiceRegistryClient} 创建默认轮询
 *       选择器；</li>
 *   <li>宿主应用可提供自定义 {@link HttpTransport}，接入统一网关或 HTTP 客户端；
 *       未提供时使用 JDK 最小实现；</li>
 *   <li>最终只创建一个 {@link AegisIdClient} Bean，业务代码只依赖最小接口。</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AegisIdClientProperties.class)
@ConditionalOnProperty(prefix = "aegis.id.client", name = "mode",
        havingValue = "REMOTE")
public class RemoteAegisIdClientAutoConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.client.remote", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(ServiceEndpointSelector.class)
    @ConditionalOnBean(ServiceRegistryClient.class)
    public RoundRobinServiceEndpointSelector aegisIdClientEndpointSelector(
            ServiceRegistryClient registryClient,
            AegisIdClientProperties properties) {
        properties.validateForRemote();
        return new RoundRobinServiceEndpointSelector(
                registryClient, properties.getRemote().getFailureCooldownMillis());
    }

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.client.remote", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(HttpTransport.class)
    public HttpUrlConnectionTransport aegisIdClientHttpTransport(
            AegisIdClientProperties properties) {
        properties.validateForRemote();
        return new HttpUrlConnectionTransport(
                properties.getRemote().getMaxResponseBytes());
    }

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.client.remote", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    @ConditionalOnMissingBean(AegisIdClient.class)
    public AegisIdClient aegisIdClient(
            ObjectProvider<ServiceEndpointSelector> selectorProvider,
            ObjectProvider<HttpTransport> transportProvider,
            AegisIdClientProperties properties) {
        properties.validateForRemote();
        ServiceEndpointSelector selector = selectorProvider.getIfAvailable();
        HttpTransport transport = transportProvider.getIfAvailable();
        if (selector == null) {
            throw new BeanCreationException(
                    "REMOTE client requires a ServiceEndpointSelector bean or "
                            + "a ServiceRegistryClient bean for the default selector");
        }
        if (transport == null) {
            throw new BeanCreationException(
                    "REMOTE client requires an HttpTransport bean");
        }
        return new RemoteAegisIdClient(
                selector,
                transport,
                properties.getRemote().getServiceName(),
                properties.getRemote().getToken(),
                properties.getRemote().getConnectTimeoutMillis(),
                properties.getRemote().getReadTimeoutMillis(),
                properties.getRemote().getMaxAttempts());
    }
}
