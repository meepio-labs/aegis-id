package com.meepio.middleware.aegis.id.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 简单轮询选择器。
 *
 * <p>该实现只做内存内轮询和临时失败隔离，不提供权重、一致性哈希、亲和路由
 * 或生产级熔断。生产可替换为更复杂的实现，但不得修改权威状态。</p>
 */
public final class RoundRobinServiceEndpointSelector
        implements ServiceEndpointSelector {
    private final ServiceRegistryClient client;
    /** 失败实例的冷却毫秒数。 */
    private final long failureCooldownMillis;
    /** instanceKey -> 恢复时间戳。 */
    private final ConcurrentHashMap<String, Long> failedUntil =
            new ConcurrentHashMap<String, Long>();
    private final AtomicInteger cursor = new AtomicInteger();

    public RoundRobinServiceEndpointSelector(ServiceRegistryClient client) {
        this(client, 0L);
    }

    /**
     * 创建带失败隔离窗口的选择器。
     *
     * @param client 注册中心客户端
     * @param failureCooldownMillis 失败后的冷却时间
     */
    public RoundRobinServiceEndpointSelector(ServiceRegistryClient client,
            long failureCooldownMillis) {
        if (client == null) {
            throw new IllegalArgumentException("client must not be null");
        }
        if (failureCooldownMillis < 0) {
            throw new IllegalArgumentException(
                    "failureCooldownMillis must not be negative");
        }
        this.client = client;
        this.failureCooldownMillis = failureCooldownMillis;
    }

    @Override
    public ServiceInstanceInfo select(String serviceName) {
        List<ServiceInstanceInfo> instances = client.getInstances(serviceName);
        List<ServiceInstanceInfo> candidates = new ArrayList<ServiceInstanceInfo>();
        long now = System.currentTimeMillis();
        for (ServiceInstanceInfo instance : instances) {
            if (!instance.isHealthy()) {
                continue;
            }
            Long until = failedUntil.get(key(serviceName, instance));
            if (until != null && until > now) {
                continue;
            }
            candidates.add(instance);
        }
        if (candidates.isEmpty()) {
            throw new ServiceRegistryException(
                    "no healthy instances available for service: " + serviceName);
        }
        Collections.sort(candidates, new Comparator<ServiceInstanceInfo>() {
            @Override
            public int compare(ServiceInstanceInfo left, ServiceInstanceInfo right) {
                return left.getInstanceId().compareTo(right.getInstanceId());
            }
        });
        int index = Math.abs(cursor.getAndIncrement() % candidates.size());
        return candidates.get(index);
    }

    @Override
    public void markFailure(ServiceInstanceInfo instance, Throwable error) {
        if (instance == null) {
            throw new ServiceRegistryException("instance must not be null");
        }
        failedUntil.put(key(instance.getServiceName(), instance),
                System.currentTimeMillis() + failureCooldownMillis);
    }

    private String key(String serviceName, ServiceInstanceInfo instance) {
        return serviceName + "/" + instance.getInstanceId();
    }
}
