package com.meepio.middleware.aegis.id.admin.failover.mapper;

/**
 * MyBatis 会话查询对象。
 *
 * <p>领域查询对象是不可变的，用于服务层；该对象是 MyBatis 动态 SQL 的
 * JavaBean 参数，字段语义完全一致。</p>
 */
public final class SlotFailoverSessionQuery {

    /** 返回条数上限。 */
    private final int limit;

    /** 可选场景过滤。 */
    private final String sceneId;

    /** 可选槽过滤。 */
    private final Integer slotId;

    /** 可选状态过滤，存储枚举名称。 */
    private final String status;

    public SlotFailoverSessionQuery(int limit, String sceneId,
                                    Integer slotId, String status) {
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
