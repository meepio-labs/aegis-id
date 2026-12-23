package com.meepio.middleware.aegis.id.admin.incident;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 平台管理事件的不可变快照。
 *
 * <p>事件是控制面证据的入口：它不直接修改 slot / range / alloc 状态，只
 * 记录检测结果、推荐恢复动作和外部工单链接。真正的高危恢复动作仍必须
 * 读取实时权威状态、创建审批单并二次确认。</p>
 *
 * <p>幂等键是 {@code sourceFingerprint}。定时对账的监听器重放同一份
 * {@link com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport}
 * 时，会得到同一个事件，而不是重复创建 P0 事件。</p>
 */
public final class AdminIncidentRecord {

    /** 平台事件 ID，服务端生成。 */
    private final String eventId;

    /** 事件来源类型；当前只有 RECONCILIATION，后续可扩展 DB / JVM / 路由。 */
    private final String sourceType;

    /** 来源事件指纹，SHA-256；同一来源报告重放时幂等。 */
    private final String sourceFingerprint;

    /** 影响场景。 */
    private final String sceneId;

    /** 影响槽。 */
    private final int slotId;

    /** 事件级别。 */
    private final AdminIncidentSeverity severity;

    /** 触发事件的 CRITICAL 稳定错误码。 */
    private final List<String> criticalCodes;

    /** 事件状态。 */
    private final AdminIncidentStatus status;

    /** 事件标题，用于列表和告警展示。 */
    private final String title;

    /** 事件摘要，说明影响和当前证据。 */
    private final String summary;

    /**
     * 推荐的恢复审批类型。
     *
     * <p>取值为 RESUME_SLOT / PROMOTE_DB_ONLY / MANUAL_REVIEW。该字段只是
     * 建议，不会自动创建或消费审批单。</p>
     */
    private final String recommendedApprovalType;

    /** 推荐原因，必须解释为什么选择该恢复路径。 */
    private final String recommendationReason;

    /** 外部工单 ID；未联动或联动失败时为 null。 */
    private final String ticketId;

    /** 外部工单链接；可为空。 */
    private final String ticketUrl;

    /** 工单联动状态。 */
    private final AdminIncidentTicketStatus ticketStatus;

    /** 工单联动失败原因；仅 FAILED 时可能有值。 */
    private final String ticketError;

    /** 事件创建时间，毫秒时间戳。 */
    private final long createdAtMillis;

    /** 事件最后更新时间，毫秒时间戳。 */
    private final long updatedAtMillis;

    public AdminIncidentRecord(String eventId,
                               String sourceType,
                               String sourceFingerprint,
                               String sceneId,
                               int slotId,
                               AdminIncidentSeverity severity,
                               List<String> criticalCodes,
                               AdminIncidentStatus status,
                               String title,
                               String summary,
                               String recommendedApprovalType,
                               String recommendationReason,
                               String ticketId,
                               String ticketUrl,
                               AdminIncidentTicketStatus ticketStatus,
                               String ticketError,
                               long createdAtMillis,
                               long updatedAtMillis) {
        this.eventId = Objects.requireNonNull(eventId, "eventId");
        this.sourceType = Objects.requireNonNull(sourceType, "sourceType");
        this.sourceFingerprint = Objects.requireNonNull(sourceFingerprint,
                "sourceFingerprint");
        this.sceneId = Objects.requireNonNull(sceneId, "sceneId");
        this.slotId = slotId;
        this.severity = Objects.requireNonNull(severity, "severity");
        this.criticalCodes = Collections.unmodifiableList(
                new ArrayList<String>(criticalCodes == null
                        ? Collections.<String>emptyList() : criticalCodes));
        this.status = Objects.requireNonNull(status, "status");
        this.title = Objects.requireNonNull(title, "title");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.recommendedApprovalType = Objects.requireNonNull(
                recommendedApprovalType, "recommendedApprovalType");
        this.recommendationReason = Objects.requireNonNull(
                recommendationReason, "recommendationReason");
        this.ticketId = ticketId;
        this.ticketUrl = ticketUrl;
        this.ticketStatus = Objects.requireNonNull(ticketStatus, "ticketStatus");
        this.ticketError = ticketError;
        this.createdAtMillis = createdAtMillis;
        this.updatedAtMillis = updatedAtMillis;
    }

    /** 返回状态推进后的新快照；原对象保持不可变。 */
    public AdminIncidentRecord withStatus(AdminIncidentStatus target,
                                          long updatedAtMillis) {
        return new AdminIncidentRecord(eventId, sourceType, sourceFingerprint,
                sceneId, slotId, severity, criticalCodes, target, title, summary,
                recommendedApprovalType, recommendationReason, ticketId, ticketUrl,
                ticketStatus, ticketError, createdAtMillis, updatedAtMillis);
    }

    /** 返回工单联动后的新快照；原对象保持不可变。 */
    public AdminIncidentRecord withTicket(String ticketId,
                                          String ticketUrl,
                                          AdminIncidentTicketStatus ticketStatus,
                                          String ticketError,
                                          long updatedAtMillis) {
        return new AdminIncidentRecord(eventId, sourceType, sourceFingerprint,
                sceneId, slotId, severity, criticalCodes, status, title, summary,
                recommendedApprovalType, recommendationReason, ticketId, ticketUrl,
                ticketStatus, ticketError, createdAtMillis, updatedAtMillis);
    }

    public String getEventId() {
        return eventId;
    }

    public String getSourceType() {
        return sourceType;
    }

    public String getSourceFingerprint() {
        return sourceFingerprint;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public AdminIncidentSeverity getSeverity() {
        return severity;
    }

    public List<String> getCriticalCodes() {
        return criticalCodes;
    }

    public AdminIncidentStatus getStatus() {
        return status;
    }

    public String getTitle() {
        return title;
    }

    public String getSummary() {
        return summary;
    }

    public String getRecommendedApprovalType() {
        return recommendedApprovalType;
    }

    public String getRecommendationReason() {
        return recommendationReason;
    }

    public String getTicketId() {
        return ticketId;
    }

    public String getTicketUrl() {
        return ticketUrl;
    }

    public AdminIncidentTicketStatus getTicketStatus() {
        return ticketStatus;
    }

    public String getTicketError() {
        return ticketError;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public long getUpdatedAtMillis() {
        return updatedAtMillis;
    }

    @Override
    public String toString() {
        return "AdminIncidentRecord{eventId='" + eventId + "', sourceType='"
                + sourceType + "', sceneId='" + sceneId + "', slotId="
                + slotId + ", severity=" + severity + ", status=" + status
                + ", criticalCodes=" + criticalCodes + ", recommendedApprovalType='"
                + recommendedApprovalType + "', ticketStatus=" + ticketStatus + "}";
    }
}
