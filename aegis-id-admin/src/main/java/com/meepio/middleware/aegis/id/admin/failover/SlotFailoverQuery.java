package com.meepio.middleware.aegis.id.admin.failover;

/**
 * 槽故障切换会话查询条件。
 *
 * <p>过滤字段全部可选，limit 由控制层限制在 1～1000。查询结果只用于
 * 展示和恢复，不参与权威状态推导。</p>
 */
public final class SlotFailoverQuery {

    /** 返回条数上限。 */
    private final int limit;

    /** 可选：按场景过滤。 */
    private final String sceneId;

    /** 可选：按槽过滤。 */
    private final Integer slotId;

    /** 可选：按会话状态过滤。 */
    private final SlotFailoverStatus status;

    public SlotFailoverQuery(int limit, String sceneId, Integer slotId,
                             SlotFailoverStatus status) {
        if (limit <= 0) {
            throw new IllegalArgumentException(
                    "slot failover query limit must be positive");
        }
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

    public SlotFailoverStatus getStatus() {
        return status;
    }
}
