package com.meepio.middleware.aegis.id.core.reconcile;

/**
 * 对账目标。
 *
 * <p>当前工程还没有场景/槽列表 API，因此调度方显式注册目标。管理后台实现
 * 后可以由场景元数据自动生成目标列表。</p>
 */
public final class ReconciliationTarget {
    private final String sceneId;
    private final int slotId;

    public ReconciliationTarget(String sceneId, int slotId) {
        this.sceneId = sceneId;
        this.slotId = slotId;
    }

    public static ReconciliationTarget of(String sceneId, int slotId) {
        return new ReconciliationTarget(sceneId, slotId);
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }
}
