package com.meepio.middleware.aegis.id.admin.api;

/**
 * 手动对账请求。
 *
 * <p>对账是只读操作，不会修改 epoch、cursor 或授权状态。它用于值班确认
 * DB 与 Redis 观测是否一致；发现 CRITICAL 后应先冻结，再进入恢复流程。</p>
 */
public final class ReconcileRequest extends AdminOperationRequest {

    /** 目标场景。 */
    private String sceneId;

    /** 目标逻辑槽。 */
    private int slotId;

    public void validate() {
        requireOperatorAndReason();
        if (isBlank(sceneId)) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
        if (slotId < 0) {
            throw new IllegalArgumentException("slotId must not be negative");
        }
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public void setSlotId(int slotId) {
        this.slotId = slotId;
    }
}
