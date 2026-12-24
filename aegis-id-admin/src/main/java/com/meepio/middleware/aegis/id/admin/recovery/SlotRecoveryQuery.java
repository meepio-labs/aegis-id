package com.meepio.middleware.aegis.id.admin.recovery;

/**
 * 恢复会话查询条件。
 *
 * <p>limit、sceneId、slotId、status 都由服务端校验，避免管理后台任意
 * 拉取无限历史。查询结果按创建时间倒序返回，便于值班先看到最新事故。</p>
 */
public final class SlotRecoveryQuery {

    /** 最多返回条数，服务层要求必须为正数。 */
    private final int limit;

    /** 可选场景过滤。 */
    private final String sceneId;

    /** 可选槽过滤。 */
    private final Integer slotId;

    /** 可选状态过滤。 */
    private final SlotRecoveryStatus status;

    public SlotRecoveryQuery(int limit, String sceneId, Integer slotId,
                             SlotRecoveryStatus status) {
        this.limit = limit;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.status = status;
    }

    public int getLimit() {
        return limit;
    }

    public String getSceneId() {
        return sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public SlotRecoveryStatus getStatus() {
        return status;
    }
}
