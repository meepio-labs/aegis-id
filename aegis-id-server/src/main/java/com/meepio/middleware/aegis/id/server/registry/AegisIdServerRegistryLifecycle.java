package com.meepio.middleware.aegis.id.server.registry;

import com.meepio.middleware.aegis.id.registry.ServiceInstanceInfo;
import com.meepio.middleware.aegis.id.registry.ServiceRegistryClient;
import com.meepio.middleware.aegis.id.server.boot.AegisIdServerProperties;
import org.springframework.context.SmartLifecycle;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 服务实例注册生命周期。
 *
 * <p>注册中心只影响服务发现，不影响唯一性和故障恢复。本类启动时注册当前
 * 实例，停止时反注册；如果注册中心异常，异常会向外抛出，避免静默失联。</p>
 */
public final class AegisIdServerRegistryLifecycle implements SmartLifecycle {
    /** 注册中心客户端。 */
    private final ServiceRegistryClient client;

    /** 注册配置。 */
    private final AegisIdServerProperties.Registry properties;

    /** 是否已启动。 */
    private final AtomicBoolean running = new AtomicBoolean(false);

    /** 当前注册的实例。 */
    private volatile ServiceInstanceInfo instance;

    public AegisIdServerRegistryLifecycle(ServiceRegistryClient client,
            AegisIdServerProperties.Registry properties) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        properties.validate();
        this.client = client;
        this.properties = properties;
    }

    @Override
    public void start() {
        if (running.compareAndSet(false, true)) {
            instance = buildInstance();
            client.register(instance);
        }
    }

    @Override
    public void stop() {
        if (running.compareAndSet(true, false)) {
            ServiceInstanceInfo current = instance;
            if (current != null) {
                client.deregister(current);
            }
            instance = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    /** 当前注册实例，测试和观测用。 */
    public ServiceInstanceInfo getInstance() {
        return instance;
    }

    private ServiceInstanceInfo buildInstance() {
        String instanceId = properties.getInstanceId();
        if (instanceId == null || instanceId.trim().isEmpty()) {
            instanceId = UUID.randomUUID().toString();
        }
        return ServiceInstanceInfo.builder()
                .serviceName(properties.getServiceName())
                .instanceId(instanceId)
                .host(properties.getHost())
                .port(properties.getPort())
                .protocol(properties.getProtocol())
                .version(properties.getVersion())
                .region(properties.getRegion())
                .zone(properties.getZone())
                .weight(properties.getWeight())
                .healthy(properties.isHealthy())
                .build();
    }
}
