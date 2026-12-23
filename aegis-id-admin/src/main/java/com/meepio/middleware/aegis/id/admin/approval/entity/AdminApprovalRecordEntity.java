package com.meepio.middleware.aegis.id.admin.approval.entity;

import java.util.Date;

/**
 * {@code id_admin_approval_record} 表的 MyBatis 映射对象。
 *
 * <p>一行就是一张审批单的当前状态。审批提交、决策和消费都通过条件更新
 * 修改同一行，保证 approvalId 全局唯一且终态不可回退。</p>
 */
public final class AdminApprovalRecordEntity {
    /** 审批单 ID，主键。 */
    private String approvalId;
    /** 高危操作类型，必须与实际执行请求完全一致。 */
    private String operationType;
    /** 目标场景；场景级操作可为 null。 */
    private String sceneId;
    /** 目标槽；场景级操作可为 null。 */
    private Integer slotId;
    /** 发起人 ID，来自服务端认证主体。 */
    private String requesterId;
    /** 发起人认证来源。 */
    private String requesterSource;
    /** 发起原因。 */
    private String reason;
    /** 审批时的目标状态快照或目标契约。 */
    private String targetSnapshot;
    /** 审批状态：PENDING / APPROVED / REJECTED / CANCELED / CONSUMED。 */
    private String status;
    /** 审批人 ID；未决策时为 null。 */
    private String approverId;
    /** 审批人认证来源。 */
    private String approverSource;
    /** 审批意见。 */
    private String decisionReason;
    /** 申请时间，毫秒时间戳。 */
    private long createdAtMillis;
    /** 决策时间，毫秒时间戳；未决策为 0。 */
    private Long decidedAtMillis;
    /** 消费时间，毫秒时间戳；未消费为 0。 */
    private Long consumedAtMillis;
    /** 记录落库时间。 */
    private Date recordedAt;

    public String getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(String approvalId) {
        this.approvalId = approvalId;
    }

    public String getOperationType() {
        return operationType;
    }

    public void setOperationType(String operationType) {
        this.operationType = operationType;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public void setSlotId(Integer slotId) {
        this.slotId = slotId;
    }

    public String getRequesterId() {
        return requesterId;
    }

    public void setRequesterId(String requesterId) {
        this.requesterId = requesterId;
    }

    public String getRequesterSource() {
        return requesterSource;
    }

    public void setRequesterSource(String requesterSource) {
        this.requesterSource = requesterSource;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getTargetSnapshot() {
        return targetSnapshot;
    }

    public void setTargetSnapshot(String targetSnapshot) {
        this.targetSnapshot = targetSnapshot;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getApproverId() {
        return approverId;
    }

    public void setApproverId(String approverId) {
        this.approverId = approverId;
    }

    public String getApproverSource() {
        return approverSource;
    }

    public void setApproverSource(String approverSource) {
        this.approverSource = approverSource;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public void setDecisionReason(String decisionReason) {
        this.decisionReason = decisionReason;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public void setCreatedAtMillis(long createdAtMillis) {
        this.createdAtMillis = createdAtMillis;
    }

    public Long getDecidedAtMillis() {
        return decidedAtMillis;
    }

    public void setDecidedAtMillis(Long decidedAtMillis) {
        this.decidedAtMillis = decidedAtMillis;
    }

    public Long getConsumedAtMillis() {
        return consumedAtMillis;
    }

    public void setConsumedAtMillis(Long consumedAtMillis) {
        this.consumedAtMillis = consumedAtMillis;
    }

    public Date getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Date recordedAt) {
        this.recordedAt = recordedAt;
    }
}
