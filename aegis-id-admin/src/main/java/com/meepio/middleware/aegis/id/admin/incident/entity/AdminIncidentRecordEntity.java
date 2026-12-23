package com.meepio.middleware.aegis.id.admin.incident.entity;

import java.util.Date;

/**
 * {@code id_admin_incident_record} 表的 MyBatis 映射对象。
 *
 * <p>一行就是一个管理事件的当前快照。事件来源指纹上有唯一约束，保证同一份
 * CRITICAL 对账报告重放时不会创建第二个 P0 事件；状态和工单字段通过条件
 * UPDATE 推进，不允许直接覆盖历史。</p>
 */
public final class AdminIncidentRecordEntity {
    /** 平台事件 ID，主键。 */
    private String eventId;
    /** 事件来源类型；当前为 RECONCILIATION。 */
    private String sourceType;
    /** 来源指纹，SHA-256；是自动事件创建的幂等键。 */
    private String sourceFingerprint;
    /** 影响场景。 */
    private String sceneId;
    /** 影响槽。 */
    private int slotId;
    /** 事件级别：P0 / P1 / P2。 */
    private String severity;
    /** CRITICAL 稳定错误码，使用分号分隔后落库。 */
    private String criticalCodes;
    /** 事件状态：OPEN / PROCESSING / CLOSED。 */
    private String status;
    /** 事件标题。 */
    private String title;
    /** 事件摘要，包含触发时间、错误码和证据规模。 */
    private String summary;
    /** 推荐恢复审批类型。 */
    private String recommendedApprovalType;
    /** 推荐原因。 */
    private String recommendationReason;
    /** 外部工单 ID；未联动或失败时为 null。 */
    private String ticketId;
    /** 外部工单链接。 */
    private String ticketUrl;
    /** 工单状态：NONE / LINKED / FAILED。 */
    private String ticketStatus;
    /** 工单失败原因；仅 FAILED 时可能有值。 */
    private String ticketError;
    /** 事件创建时间，毫秒时间戳。 */
    private long createdAtMillis;
    /** 事件最后更新时间，毫秒时间戳。 */
    private long updatedAtMillis;
    /** 记录落库时间，与业务时间戳分开存储。 */
    private Date recordedAt;

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public String getSourceFingerprint() {
        return sourceFingerprint;
    }

    public void setSourceFingerprint(String sourceFingerprint) {
        this.sourceFingerprint = sourceFingerprint;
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

    public String getSeverity() {
        return severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public String getCriticalCodes() {
        return criticalCodes;
    }

    public void setCriticalCodes(String criticalCodes) {
        this.criticalCodes = criticalCodes;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getRecommendedApprovalType() {
        return recommendedApprovalType;
    }

    public void setRecommendedApprovalType(String recommendedApprovalType) {
        this.recommendedApprovalType = recommendedApprovalType;
    }

    public String getRecommendationReason() {
        return recommendationReason;
    }

    public void setRecommendationReason(String recommendationReason) {
        this.recommendationReason = recommendationReason;
    }

    public String getTicketId() {
        return ticketId;
    }

    public void setTicketId(String ticketId) {
        this.ticketId = ticketId;
    }

    public String getTicketUrl() {
        return ticketUrl;
    }

    public void setTicketUrl(String ticketUrl) {
        this.ticketUrl = ticketUrl;
    }

    public String getTicketStatus() {
        return ticketStatus;
    }

    public void setTicketStatus(String ticketStatus) {
        this.ticketStatus = ticketStatus;
    }

    public String getTicketError() {
        return ticketError;
    }

    public void setTicketError(String ticketError) {
        this.ticketError = ticketError;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public void setCreatedAtMillis(long createdAtMillis) {
        this.createdAtMillis = createdAtMillis;
    }

    public long getUpdatedAtMillis() {
        return updatedAtMillis;
    }

    public void setUpdatedAtMillis(long updatedAtMillis) {
        this.updatedAtMillis = updatedAtMillis;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
