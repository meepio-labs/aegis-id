package com.meepio.middleware.aegis.id.admin.api;

/**
 * 提升槽 epoch 并进入 DB_ONLY 的编排请求。
 *
 * <p>调用该接口前，会话必须已经完成隔离和前沿收集。审批单必须绑定
 * PROMOTE_DB_ONLY、scene、slot 和当前操作人，并在执行前一次性消费。</p>
 */
public final class PromoteSlotFailoverRequest extends AdminOperationRequest {

    /** 已审批通过的内置审批单 ID。 */
    private String approvalId;

    /** 必须为 true。 */
    private boolean approved;

    /** 必须精确等于 PROMOTE_DB_ONLY。 */
    private String confirmText;

    public void validate() {
        requireReason();
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException(
                    "approvalId must not be blank");
        }
        requireConfirmation(approved, confirmText, "PROMOTE_DB_ONLY");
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
