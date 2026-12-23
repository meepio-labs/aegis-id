package com.meepio.middleware.aegis.id.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版注册中心客户端。
 *
 * <p>该实现用于本地测试、演示和协议验证，不具备跨进程发现能力。
 * 生产必须替换为自研注册中心或其他注册中心适配器。</p>
 */
public final class InMemoryServiceRegistryClient implements ServiceRegistryClient {
    /** serviceName -> instanceId -> instance。 */
    private final Map<String, Map<String, ServiceInstanceInfo>> services =
            new ConcurrentHashMap<String, Map<String, ServiceInstanceInfo>>();

    @Override
    public void register(ServiceInstanceInfo instance) {
        if (instance == null) {
            throw new ServiceRegistryException("instance must not be null");
        }
        Map<String, ServiceInstanceInfo> instances =
                services.computeIfAbsent(instance.getServiceName(),
                        key -> new ConcurrentHashMap<String, ServiceInstanceInfo>());
        instances.put(instance.getInstanceId(), instance);
    }

    @Override
    public void deregister(ServiceInstanceInfo instance) {
        if (instance == null) {
            throw new ServiceRegistryException("instance must not be null");
        }
        Map<String, ServiceInstanceInfo> instances =
                services.get(instance.getServiceName());
        if (instances == null) {
            return;
        }
        instances.remove(instance.getInstanceId());
        if (instances.isEmpty()) {
            services.remove(instance.getServiceName(), instances);
        }
    }

    @Override
    public List<ServiceInstanceInfo> getInstances(String serviceName) {
        if (serviceName == null || serviceName.trim().isEmpty()) {
            throw new ServiceRegistryException("serviceName must not be blank");
        }
        Map<String, ServiceInstanceInfo> instances = services.get(serviceName);
        if (instances == null || instances.isEmpty()) {
            throw new ServiceRegistryException(
                    "no instances available for service: " + serviceName);
        }
        List<ServiceInstanceInfo> result =
                new ArrayList<ServiceInstanceInfo>(instances.values());
        Collections.sort(result, new Comparator<ServiceInstanceInfo>() {
            @Override
            public int compare(ServiceInstanceInfo left, ServiceInstanceInfo right) {
                return left.getInstanceId().compareTo(right.getInstanceId());
            }
        });
        return Collections.unmodifiableList(result);
    }

    /** 清空全部注册数据，仅用于测试。 */
    public void clear() {
        services.clear();
    }
}
