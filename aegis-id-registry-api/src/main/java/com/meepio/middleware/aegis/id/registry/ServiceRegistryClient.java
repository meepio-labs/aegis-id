package com.meepio.middleware.aegis.id.registry;

import java.util.List;

/**
 * 注册中心客户端的中性 SPI。
 *
 * <p>该接口只描述服务发现，不描述发号权威，也不描述故障恢复。实现不得
 * 修改 DB / Redis 状态，也不得触发 epoch / route_version 变化。</p>
 */
public interface ServiceRegistryClient {
    /**
     * 注册服务实例。
     *
     * @param instance 实例描述
     */
    void register(ServiceInstanceInfo instance);

    /**
     * 反注册服务实例，服务优雅下线时必须调用。
     *
     * @param instance 实例描述
     */
    void deregister(ServiceInstanceInfo instance);

    /**
     * 查询指定服务的实例列表。
     *
     * @param serviceName 服务名
     * @return 实例列表，不允许返回 null；无实例时抛出明确异常
     */
    List<ServiceInstanceInfo> getInstances(String serviceName);
}
