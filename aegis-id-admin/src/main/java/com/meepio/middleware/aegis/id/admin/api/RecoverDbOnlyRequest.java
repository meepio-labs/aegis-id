package com.meepio.middleware.aegis.id.admin.api;

/**
 * 从 DB_ONLY 受控恢复到 NORMAL 的请求。
 *
 * <p>恢复不是普通 resume：调用方必须证明新的 Redis bucket 已重建、
 * 旧 DB_ONLY 补段入口已停止，并携带审批单。执行后当前 DB_ONLY 代次的
 * 未终态小批会被永久废弃，不能重新安装到 Redis。</p>
 */
public final class RecoverDbOnlyRequest extends AdminOperationRequest {

    /** 操作员读取到的当前 epoch；与服务端不一致时 CAS 失败。 */
    private long expectedEpoch;

    /** 操作员读取到的 DB_ONLY routeVersion；防止旧请求重复恢复。 */
    private long expectedRouteVersion;

    /** 新的 Redis bucket；必须是空 bucket 或已按新代次重建的 bucket。 */
    private String newRedisBucket;

    /** 必须为 true：新 Redis bucket 已经重建并通过基础可用性检查。 */
    private boolean redisReady;

    /** 必须为 true：旧 DB_ONLY 补段入口已经停止并被隔离。 */
    private boolean oldEntryStopped;

    /** 审批已完成。 */
    private boolean approved;

    /** 必须精确等于 RECOVER_DB_ONLY。 */
    private String confirmText;

    /** 已审批通过的审批单 ID；执行前一次性消费。 */
    private String approvalId;

    public void validate() {
        requireReason();
        if (expectedEpoch < 0 || expectedRouteVersion < 0) {
            throw new IllegalArgumentException(
                    "expectedEpoch and expectedRouteVersion must not be negative");
        }
        if (newRedisBucket == null || newRedisBucket.trim().isEmpty()) {
            throw new IllegalArgumentException("newRedisBucket must not be blank");
        }
        if (!redisReady || !oldEntryStopped) {
            throw new IllegalArgumentException(
                    "redisReady and oldEntryStopped must both be true");
        }
        requireConfirmation(approved, confirmText, "RECOVER_DB_ONLY");
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException(
                    "approvalId must not be blank for RECOVER_DB_ONLY");
        }
    }

    public long getExpectedEpoch() {
        return expectedEpoch;
    }

    public void setExpectedEpoch(long expectedEpoch) {
        this.expectedEpoch = expectedEpoch;
    }

    public long getExpectedRouteVersion() {
        return expectedRouteVersion;
    }

    public void setExpectedRouteVersion(long expectedRouteVersion) {
        this.expectedRouteVersion = expectedRouteVersion;
    }

    public String getNewRedisBucket() {
        return newRedisBucket;
    }

    public void setNewRedisBucket(String newRedisBucket) {
        this.newRedisBucket = newRedisBucket;
    }

    public boolean isRedisReady() {
        return redisReady;
    }

    public void setRedisReady(boolean redisReady) {
        this.redisReady = redisReady;
    }

    public boolean isOldEntryStopped() {
        return oldEntryStopped;
    }

    public void setOldEntryStopped(boolean oldEntryStopped) {
        this.oldEntryStopped = oldEntryStopped;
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
