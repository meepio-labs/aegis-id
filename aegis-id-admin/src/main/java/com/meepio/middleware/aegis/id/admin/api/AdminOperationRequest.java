package com.meepio.middleware.aegis.id.admin.api;

/**
 * 管理写操作请求的公共基类。
 *
 * <p>所有会改变平台状态的操作都必须携带 operator 和 reason。这个要求不是
 * 形式主义：故障复盘时必须能回答“谁在什么原因下冻结了槽、提升了 epoch
 * 或关闭了场景”。</p>
 */
public abstract class AdminOperationRequest {

    /** 操作人账号；不能为空。 */
    private String operator;

    /** 操作原因；不能为空，应包含故障单号或审批单号。 */
    private String reason;

    /** 校验公共审计字段。校验失败时返回 400，不会触碰底层服务。 */
    protected void requireOperatorAndReason() {
        if (isBlank(operator)) {
            throw new IllegalArgumentException("operator must not be blank");
        }
        if (isBlank(reason)) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }

    protected static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    protected static void requireConfirmation(boolean approved, String confirmText,
                                              String expectedText) {
        if (!approved) {
            throw new IllegalArgumentException(
                    "approved must be true for " + expectedText);
        }
        if (!expectedText.equals(confirmText)) {
            throw new IllegalArgumentException(
                    "confirmText must be exactly " + expectedText);
        }
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
