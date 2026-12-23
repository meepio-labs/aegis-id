package com.meepio.middleware.aegis.id.registry;

/**
 * 服务实例选择策略。
 *
 * <p>该接口只负责路由选择，不参与唯一性协议和故障恢复决策。</p>
 */
public interface ServiceEndpointSelector {
    /**
     * 为一次调用选择服务实例。
     *
     * @param serviceName 服务名
     * @return 选中的实例
     */
    ServiceInstanceInfo select(String serviceName);

    /**
     * 标记调用失败，供健康检查或临时摘除策略使用。
     *
     * @param instance 实例描述
     * @param error 失败原因
     */
    void markFailure(ServiceInstanceInfo instance, Throwable error);
}
