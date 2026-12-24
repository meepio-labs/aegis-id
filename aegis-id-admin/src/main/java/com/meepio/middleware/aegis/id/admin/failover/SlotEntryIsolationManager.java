package com.meepio.middleware.aegis.id.admin.failover;

/**
 * 槽旧入口隔离 SPI。
 *
 * <p>该接口用于接入真实的基础设施控制能力。管理后台不能把请求体里的
 * {@code entryIsolated=true} 当作物理隔离证明；必须由适配器执行或验证
 * 一个可审计动作，并返回 evidence 与确认前沿。</p>
 *
 * <p>实现要求：</p>
 * <ul>
 *   <li>isolate 必须尽量幂等，重复提交返回同一证据；</li>
 *   <li>verify 必须独立确认，不依赖 isolate 的内存返回值；</li>
 *   <li>无法确认旧主死亡或旧连接关闭时返回 false；</li>
 *   <li>不得修改 DB 发号权威状态，权威推进仍由 SlotFailoverService 执行。</li>
 * </ul>
 */
public interface SlotEntryIsolationManager {

    /** 执行或登记一次旧入口隔离动作。 */
    SlotEntryIsolationResult isolate(SlotEntryIsolationCommand command);

    /** 独立验证旧入口当前是否已经隔离。 */
    boolean verify(String sceneId, int slotId, long expectedEpoch, String evidence);
}
