package com.meepio.middleware.aegis.id.admin.failover;

/**
 * 人工隔离适配器。
 *
 * <p>该实现不会关闭任何网络入口，只是把操作员提供的隔离证据登记为
 * verified。它只能用于内网演练或已有平台无法自动化的应急流程，并且必须
 * 通过配置显式启用。生产推荐提供真实适配器，例如代理路由开关、Redis
 * ACL 变更或旧 owner 连接封禁。</p>
 */
public final class ManualSlotEntryIsolationManager
        implements SlotEntryIsolationManager {

    @Override
    public SlotEntryIsolationResult isolate(SlotEntryIsolationCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("command must not be null");
        }
        command.validate();
        // 人工模式的 verified 语义来自操作员证据，而不是系统探测。
        // evidence 必须包含足够信息，供事后审计还原当时的隔离动作。
        return new SlotEntryIsolationResult(command.getEvidence(),
                command.getConfirmedFrontier(), true);
    }

    @Override
    public boolean verify(String sceneId, int slotId, long expectedEpoch,
                          String evidence) {
        // 人工适配器无法重新探测旧入口，只能要求证据仍然存在。
        // 如果需要自动验证，应实现自定义 SlotEntryIsolationManager。
        return sceneId != null && sceneId.trim().length() > 0
                && slotId >= 0 && expectedEpoch >= 0
                && evidence != null && evidence.trim().length() > 0;
    }
}
