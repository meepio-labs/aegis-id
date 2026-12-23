package com.meepio.middleware.aegis.id.admin.approval;

import java.util.Objects;

/**
 * 内置管理审批记录。
 *
 * <p>审批单的生命周期是：</p>
 * <pre>
 * PENDING
 *   ├─ approver != requester ─→ APPROVED ─→ CONSUMED
 *   ├─ approver != requester ─→ REJECTED
 *   └─ requester            ─→ CANCELED
 * </pre>
 *
 * <p>核心不变量：</p>
 * <ul>
 *   <li>requester 来自服务端认证主体，不能由请求体伪造；</li>
 *   <li>审批人必须与发起人不同；</li>
 *   <li>operationType / sceneId / slotId 必须与实际高危操作完全一致；</li>
 *   <li>CONSUMED 是一次性消费，之后同一 approvalId 不能再执行任何动作。</li>
 * </ul>
 */
public final class AdminApprovalRecord {

    /** 审批单 ID，由服务端生成，全局唯一。 */
    private final String approvalId;

    /** 被审批的高危操作类型，例如 RESUME_SLOT / CLOSE_SCENE。 */
    private final String operationType;

    /** 目标场景；场景级操作为 null。 */
    private final String sceneId;

    /** 目标槽；场景级操作为 null。 */
    private final Integer slotId;

    /** 发起人 ID，来自服务端认证主体。 */
    private final String requesterId;

    /** 发起人认证来源，例如 LOCAL_TOKEN / SSO / COMPANY_RBAC。 */
    private final String requesterSource;

    /** 发起原因，应包含故障单或事件上下文。 */
    private final String reason;

    /**
     * 审批时的目标状态快照。
     *
     * <p>该字段只作为审批证据，不作为执行条件；高危动作执行时仍读取实时
     * 权威状态并做条件更新。创建场景这类尚无权威状态的申请会记录目标契约。</p>
     */
    private final String targetSnapshot;

    /** 当前状态。 */
    private final AdminApprovalStatus status;

    /** 审批人 ID；未决策时为 null。 */
    private final String approverId;

    /** 审批人认证来源；未决策时为 null。 */
    private final String approverSource;

    /** 审批意见或拒绝原因；未决策时为 null。 */
    private final String decisionReason;

    /** 申请时间，毫秒时间戳。 */
    private final long createdAtMillis;

    /** 决策时间，毫秒时间戳；未决策时为 0。 */
    private final long decidedAtMillis;

    /** 消费时间，毫秒时间戳；未消费时为 0。 */
    private final long consumedAtMillis;

    public AdminApprovalRecord(String approvalId,
                               String operationType,
                               String sceneId,
                               Integer slotId,
                               String requesterId,
                               String requesterSource,
                               String reason,
                               String targetSnapshot,
                               AdminApprovalStatus status,
                               String approverId,
                               String approverSource,
                               String decisionReason,
                               long createdAtMillis,
                               long decidedAtMillis,
                               long consumedAtMillis) {
        this.approvalId = Objects.requireNonNull(approvalId, "approvalId");
        this.operationType = Objects.requireNonNull(operationType, "operationType");
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.requesterId = Objects.requireNonNull(requesterId, "requesterId");
        this.requesterSource = requesterSource;
        this.reason = reason;
        this.targetSnapshot = targetSnapshot;
        this.status = Objects.requireNonNull(status, "status");
        this.approverId = approverId;
        this.approverSource = approverSource;
        this.decisionReason = decisionReason;
        this.createdAtMillis = createdAtMillis;
        this.decidedAtMillis = decidedAtMillis;
        this.consumedAtMillis = consumedAtMillis;
    }

    /** 生成一个新的 PENDING 记录。 */
    public static AdminApprovalRecord pending(String approvalId,
                                              String operationType,
                                              String sceneId,
                                              Integer slotId,
                                              String requesterId,
                                              String requesterSource,
                                              String reason,
                                              String targetSnapshot,
                                              long createdAtMillis) {
        return new AdminApprovalRecord(approvalId, operationType, sceneId,
                slotId, requesterId, requesterSource, reason, targetSnapshot,
                AdminApprovalStatus.PENDING, null, null, null,
                createdAtMillis, 0L, 0L);
    }

    /** 返回决策后的新快照；原记录保持不可变。 */
    public AdminApprovalRecord withDecision(AdminApprovalStatus newStatus,
                                            String newApproverId,
                                            String newApproverSource,
                                            String newDecisionReason,
                                            long newDecidedAtMillis) {
        return new AdminApprovalRecord(approvalId, operationType, sceneId,
                slotId, requesterId, requesterSource, reason, targetSnapshot,
                newStatus, newApproverId, newApproverSource, newDecisionReason,
                createdAtMillis, newDecidedAtMillis, consumedAtMillis);
    }

    /** 返回消费后的新快照；原记录保持不可变。 */
    public AdminApprovalRecord withConsumed(long newConsumedAtMillis) {
        return new AdminApprovalRecord(approvalId, operationType, sceneId,
                slotId, requesterId, requesterSource, reason, targetSnapshot,
                AdminApprovalStatus.CONSUMED, approverId, approverSource,
                decisionReason, createdAtMillis, decidedAtMillis,
                newConsumedAtMillis);
    }

    public String getApprovalId() {
        return approvalId;
    }

    public String getOperationType() {
        return operationType;
    }

    public String getSceneId() {
        return sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public String getRequesterId() {
        return requesterId;
    }

    public String getRequesterSource() {
        return requesterSource;
    }

    public String getReason() {
        return reason;
    }

    public String getTargetSnapshot() {
        return targetSnapshot;
    }

    public AdminApprovalStatus getStatus() {
        return status;
    }

    public String getApproverId() {
        return approverId;
    }

    public String getApproverSource() {
        return approverSource;
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }

    public long getDecidedAtMillis() {
        return decidedAtMillis;
    }

    public long getConsumedAtMillis() {
        return consumedAtMillis;
    }
}
