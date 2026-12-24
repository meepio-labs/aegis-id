package com.meepio.middleware.aegis.id.admin.recovery.mapper;

/**
 * MyBatis 恢复会话列表查询参数。
 *
 * <p>把业务查询对象转换成简单参数对象，避免注解 SQL 直接依赖业务层类型，
 * 同时让每个过滤条件的含义保持显式。</p>
 */
public final class SlotRecoverySessionQuery {

    /** 最多返回条数。 */
    private final int limit;

    /** 可选场景过滤。 */
    private final String sceneId;

    /** 可选槽过滤。 */
    private final Integer slotId;

    /** 可选状态过滤。 */
    private final String status;

    public SlotRecoverySessionQuery(int limit, String sceneId, Integer slotId,
                                    String status) {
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

    public String getStatus() {
        return status;
    }
}
