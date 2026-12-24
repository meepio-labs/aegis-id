package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;

import java.util.Collections;
import java.util.List;

/**
 * 观测告警外发的不可变事件载荷。
 *
 * <p>通知只携带控制面已经落库的证据，不携带数据库连接信息、Redis
 * Key、Token 或完整业务样本。外部系统如果需要更多上下文，应通过
 * eventId 回到管理平台查询，避免 Webhook 泄露敏感细节。</p>
 */
public final class ObservationAlertNotification {

    /** 平台事件 ID，接收方可用它做去重和回查。 */
    private final String eventId;

    /** 事件来源类型，例如 OBSERVATION_ALERT / RECONCILIATION。 */
    private final String sourceType;

    /** 事件级别：P0 / P1 / P2。 */
    private final AdminIncidentSeverity severity;

    /** 影响场景；部分平台级事件可能为 null。 */
    private final String sceneId;

    /** 影响槽位；平台级事件使用 0。 */
    private final int slotId;

    /** 事件当前状态，供接收方决定是否重复提醒。 */
    private final String status;

    /** 事件标题。 */
    private final String title;

    /** 事件摘要和关键证据。 */
    private final String summary;

    /** 触发事件的稳定错误码列表。 */
    private final List<String> criticalCodes;

    /** 推荐的人工处置类型。 */
    private final String recommendedApprovalType;

    /** 事件创建时间，毫秒时间戳。 */
    private final long createdAtMillis;

    private ObservationAlertNotification(String eventId,
                                         String sourceType,
                                         AdminIncidentSeverity severity,
                                         String sceneId,
                                         int slotId,
                                         String status,
                                         String title,
                                         String summary,
                                         List<String> criticalCodes,
                                         String recommendedApprovalType,
                                         long createdAtMillis) {
        this.eventId = eventId;
        this.sourceType = sourceType;
        this.severity = severity;
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.status = status;
        this.title = title;
        this.summary = summary;
        this.criticalCodes = Collections.unmodifiableList(criticalCodes);
        this.recommendedApprovalType = recommendedApprovalType;
        this.createdAtMillis = createdAtMillis;
    }

    /**
     * 从事件记录生成外发载荷。
     *
     * <p>这里复制字段而不是持有 record，避免后续事件状态推进改变已经
     * 外发出去的通知内容，也避免通知对象间接暴露事件内部可变结构。</p>
     */
    public static ObservationAlertNotification from(
            AdminIncidentRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("record must not be null");
        }
        return new ObservationAlertNotification(
                record.getEventId(),
                record.getSourceType(),
                record.getSeverity(),
                record.getSceneId(),
                record.getSlotId(),
                record.getStatus().name(),
                record.getTitle(),
                record.getSummary(),
                record.getCriticalCodes(),
                record.getRecommendedApprovalType(),
                record.getCreatedAtMillis());
    }

    public String getEventId() {
        return eventId;
    }

    public String getSourceType() {
        return sourceType;
    }

    public AdminIncidentSeverity getSeverity() {
        return severity;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public String getStatus() {
        return status;
    }

    public String getTitle() {
        return title;
    }

    public String getSummary() {
        return summary;
    }

    public List<String> getCriticalCodes() {
        return criticalCodes;
    }

    public String getRecommendedApprovalType() {
        return recommendedApprovalType;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }
}
