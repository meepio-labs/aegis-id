package com.meepio.middleware.aegis.id.admin.api;

/**
 * 执行 DB_ONLY 恢复的请求。
 *
 * <p>调用前会话必须已完成 Redis 就绪和旧入口隔离。审批单必须绑定
 * RECOVER_DB_ONLY、scene、slot 和当前操作人，并在执行前一次性消费。</p>
 */
public final class RecoverSlotRequest extends AdminOperationRequest {

    /** 已审批通过的内置审批单 ID。 */
    private String approvalId;

    /** 必须为 true。 */
    private boolean approved;

    /** 必须精确等于 RECOVER_DB_ONLY。 */
    private String confirmText;

    public void validate() {
        requireReason();
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException("approvalId must not be blank");
        }
        requireConfirmation(approved, confirmText, "RECOVER_DB_ONLY");
    }

    public String getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(String approvalId) {
        this.approvalId = approvalId;
    }

    public boolean isApproved() {
        return approved;
    }

    public void setApproved(boolean approved) {
        this.approved = approved;
    }

    public String getConfirmText() {
        return confirmText;
    }

    public void setConfirmText(String confirmText) {
        this.confirmText = confirmText;
    }
}
