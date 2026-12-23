package com.meepio.middleware.aegis.id.admin.api;

/**
 * 审批同意或拒绝请求。
 *
 * <p>decisionReason 建议写明复核依据，例如对账报告 ID、故障单结论或
 * 旧入口隔离证据。审批人来自服务端认证主体，不能由请求体指定。</p>
 */
public final class ApprovalDecisionRequest extends AdminOperationRequest {

    /** 审批意见，不能为空。 */
    private String decisionReason;

    public void validate() {
        requireReason();
        if (isBlank(decisionReason)) {
            throw new IllegalArgumentException("decisionReason must not be blank");
        }
    }

    public String getDecisionReason() {
        return decisionReason;
    }

    public void setDecisionReason(String decisionReason) {
        this.decisionReason = decisionReason;
    }
}
