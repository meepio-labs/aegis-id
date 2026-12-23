package com.meepio.middleware.aegis.id.admin.api;

/**
 * 管理写操作请求的公共基类。
 *
 * <p>所有会改变平台状态的操作都必须携带 reason。操作人不再来自请求体：
 * 服务端会通过 {@code AdminSecurityManager} 认证出可信主体，并把该主体写入
 * 审计。保留 {@code operator} 字段是为了兼容旧客户端，但它不再参与权限
 * 判断，也不再作为审计中的可信操作人。</p>
 */
public abstract class AdminOperationRequest {

    /**
     * 旧协议中的操作人字段。
     *
     * @deprecated 已废弃：可信操作人来自服务端认证主体，不能由请求方声明。
     */
    @Deprecated
    private String operator;

    /** 操作原因；不能为空，应包含故障单号或审批单号。 */
    private String reason;

    /** 校验操作原因。校验失败时返回 400，不会触碰底层服务。 */
    protected void requireReason() {
        if (isBlank(reason)) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }

    /**
     * 旧校验方法。
     *
     * @deprecated 保留给外部子类兼容；当前控制面请求只强制 reason。
     */
    @Deprecated
    protected void requireOperatorAndReason() {
        requireReason();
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
