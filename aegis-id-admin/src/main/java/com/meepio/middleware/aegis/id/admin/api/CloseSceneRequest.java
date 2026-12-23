package com.meepio.middleware.aegis.id.admin.api;

/**
 * 关闭场景请求。
 *
 * <p>CLOSED 是终态，只允许查询和审计，不允许重新打开后继续发号。因此
 * 请求必须携带审批标记和精确确认文本。</p>
 */
public final class CloseSceneRequest extends AdminOperationRequest {

    /** 审批已完成。生产环境可由审批系统自动注入。 */
    private boolean approved;

    /** 必须精确等于 CLOSE_SCENE，防止误提交。 */
    private String confirmText;

    /** 已审批通过的内置审批单 ID；执行时一次性消费，不能复用。 */
    private String approvalId;

    public void validate() {
        requireReason();
        requireConfirmation(approved, confirmText, "CLOSE_SCENE");
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException(
                    "approvalId must not be blank for CLOSE_SCENE");
        }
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

    public String getApprovalId() {
        return approvalId;
    }

    public void setApprovalId(String approvalId) {
        this.approvalId = approvalId;
    }
}
