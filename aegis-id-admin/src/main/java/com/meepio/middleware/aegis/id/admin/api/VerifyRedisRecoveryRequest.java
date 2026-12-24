package com.meepio.middleware.aegis.id.admin.api;

/**
 * 验证新 Redis bucket 的请求。
 *
 * <p>operatorEvidence 是可选的人工辅助证据，例如 bucket 初始化工单号。
 * 真实就绪结论必须来自 RedisRecoveryReadinessManager 的独立探测，不能
 * 把请求体中的字段当作 verified=true。</p>
 */
public final class VerifyRedisRecoveryRequest extends AdminOperationRequest {

    /** 操作员提供的初始化或复核证据；可为空。 */
    private String operatorEvidence;

    public void validate() {
        requireReason();
    }

    public String getOperatorEvidence() {
        return operatorEvidence;
    }

    public void setOperatorEvidence(String operatorEvidence) {
        this.operatorEvidence = operatorEvidence;
    }
}
