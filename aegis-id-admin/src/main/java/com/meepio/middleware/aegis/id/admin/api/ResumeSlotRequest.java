package com.meepio.middleware.aegis.id.admin.api;

/**
 * 恢复槽请求。
 *
 * <p>恢复比冻结危险：如果故障根因未消除就把槽恢复 NORMAL，可能重新打开
 * 重复或越界窗口。因此必须携带审批标记和精确确认文本。</p>
 */
public final class ResumeSlotRequest extends AdminOperationRequest {

    /** 审批已完成，且故障原因已经确认。 */
    private boolean approved;

    /** 必须精确等于 RESUME_SLOT。 */
    private String confirmText;

    /** 已审批通过的内置审批单 ID；执行时一次性消费，不能复用。 */
    private String approvalId;

    public void validate() {
        requireReason();
        requireConfirmation(approved, confirmText, "RESUME_SLOT");
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException(
                    "approvalId must not be blank for RESUME_SLOT");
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
