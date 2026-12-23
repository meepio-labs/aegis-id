package com.meepio.middleware.aegis.id.client;

/**
 * Aegis ID 业务客户端接口。
 *
 * <p>该接口与 {@code AegisIdService} 刻意分离：</p>
 * <ul>
 *   <li>{@code AegisIdService} 是平台内部完整协议接口，包含创建场景、授权、
 *       冻结和控制面动作，不适合暴露给普通业务应用；</li>
 *   <li>{@code AegisIdClient} 是业务 SDK 的最小接口，只允许取号，不允许触发
 *       DB、Redis、epoch 或 route_version 的任何控制面状态变化。</li>
 * </ul>
 */
public interface AegisIdClient {
    /**
     * 获取下一个 ID。
     *
     * <p>REMOTE 实现中，一次 HTTP next-id 调用不是幂等调用。调用方收到异常时，
     * 无法通过响应判断服务端是否已经生成并返回过 ID。因此客户端默认不自动重试；
     * 只有不发起业务补偿时才能重试，并必须接受可能重复的业务语义。</p>
     *
     * @param sceneId 场景 ID
     * @param slotId 逻辑槽 ID，V1 布局下范围 0～255
     * @return 新生成的 ID
     */
    long nextId(String sceneId, int slotId);

    /**
     * 获取下一个 ID，并返回服务端元数据。
     *
     * <p>该方法主要用于观测、测试和跨语言网关。业务热路径可直接使用
     * {@link #nextId(String, int)}，避免多创建一个结果对象。</p>
     *
     * @param sceneId 场景 ID
     * @param slotId 逻辑槽 ID
     * @return ID 与服务端生成时间等元数据
     */
    NextIdResult nextIdWithMetadata(String sceneId, int slotId);
}
