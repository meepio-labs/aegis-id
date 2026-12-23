package com.meepio.middleware.aegis.id.admin.api;

/**
 * 发起人撤销审批请求。
 *
 * <p>只有 PENDING 状态可以撤销；已审批、已拒绝或已消费的审批单都是
 * 不可回退的历史证据。</p>
 */
public final class ApprovalCancelRequest extends AdminOperationRequest {

    /** 撤销原因，不能为空。 */
    private String cancelReason;

    public void validate() {
        requireReason();
        if (isBlank(cancelReason)) {
            throw new IllegalArgumentException("cancelReason must not be blank");
        }
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }
}
