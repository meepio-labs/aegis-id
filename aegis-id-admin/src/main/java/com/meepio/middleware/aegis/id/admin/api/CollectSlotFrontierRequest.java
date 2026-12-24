package com.meepio.middleware.aegis.id.admin.api;

/**
 * 收集槽故障切换安全前沿的请求。
 *
 * <p>operatorSafeEnd 是操作员显式确认的安全边界。无法证明某个尾部是否
 * 已对外返回时，应把它包含在该边界之前并接受永久跳号，不能留给回收流程。</p>
 */
public final class CollectSlotFrontierRequest extends AdminOperationRequest {

    /** 操作员显式确认的安全前沿；可为 null。 */
    private Long operatorSafeEnd;

    public void validate() {
        requireReason();
        if (operatorSafeEnd != null && operatorSafeEnd < 0) {
            throw new IllegalArgumentException(
                    "operatorSafeEnd must not be negative");
        }
    }

    public Long getOperatorSafeEnd() {
        return operatorSafeEnd;
    }

    public void setOperatorSafeEnd(Long operatorSafeEnd) {
        this.operatorSafeEnd = operatorSafeEnd;
    }
}
