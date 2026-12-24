package com.meepio.middleware.aegis.id.admin.incident;

/**
 * 管理事件查询条件。
 *
 * <p>所有过滤字段都是可选；limit 由控制层限制在 1～1000，避免一次请求
 * 拉取过大的事件列表。</p>
 */
public final class AdminIncidentQuery {

    /** 返回条数上限，必须为正数。 */
    private final int limit;

    /** 可选：按场景过滤。 */
    private final String sceneId;

    /** 可选：按槽过滤。 */
    private final Integer slotId;

    /** 可选：按事件状态过滤。 */
    private final AdminIncidentStatus status;

    /** 可选：按事件级别过滤。 */
    private final AdminIncidentSeverity severity;

    /** 可选：按事件来源类型过滤，便于把观测告警和对账事件分开展示。 */
    private final String sourceType;

    public AdminIncidentQuery(int limit,
                              String sceneId,
                              Integer slotId,
                              AdminIncidentStatus status,
                              AdminIncidentSeverity severity) {
        this(limit, sceneId, slotId, status, severity, null);
    }

    public AdminIncidentQuery(int limit,
                              String sceneId,
                              Integer slotId,
                              AdminIncidentStatus status,
                              AdminIncidentSeverity severity,
                              String sourceType) {
        if (limit <= 0) {
            throw new IllegalArgumentException("incident query limit must be positive");
        }
        this.limit = limit;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.status = status;
        this.severity = severity;
        this.sourceType = sourceType;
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

    public AdminIncidentStatus getStatus() {
        return status;
    }

    public AdminIncidentSeverity getSeverity() {
        return severity;
    }

    public String getSourceType() {
        return sourceType;
    }
}
