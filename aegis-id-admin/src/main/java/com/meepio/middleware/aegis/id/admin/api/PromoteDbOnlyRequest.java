package com.meepio.middleware.aegis.id.admin.api;

/**
 * 提升 epoch 并切换 DB_ONLY 的请求。
 *
 * <p>这是最高风险的控制面动作。调用方必须已经物理隔离旧 Redis 入口和旧
 * JVM 补段入口；仅修改 DB epoch 不能证明旧入口已经停止。safeAuthorizedEnd
 * 必须覆盖所有可能前沿，无法确认的尾部按永久跳号处理。</p>
 */
public final class PromoteDbOnlyRequest extends AdminOperationRequest {

    /** 调用方认为的当前 epoch；与服务端不一致时 CAS 失败。 */
    private long expectedEpoch;

    /**
     * 安全权威前沿。
     *
     * <p>只能向前推进，不能小于当前 authorizedEnd，也不能超过布局容量。
     * 无法确认的尾部应直接越过，不允许回收。</p>
     */
    private long safeAuthorizedEnd;

    /** 必须为 true：调用方确认旧 Redis / 代理 / JVM 入口已经隔离。 */
    private boolean entryIsolated;

    /** 审批已完成。 */
    private boolean approved;

    /** 必须精确等于 PROMOTE_DB_ONLY。 */
    private String confirmText;

    /** 已审批通过的内置审批单 ID；执行时一次性消费，不能复用。 */
    private String approvalId;

    public void validate() {
        requireReason();
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException("expectedEpoch must not be negative");
        }
        if (safeAuthorizedEnd < 0) {
            throw new IllegalArgumentException(
                    "safeAuthorizedEnd must not be negative");
        }
        if (!entryIsolated) {
            throw new IllegalArgumentException(
                    "entryIsolated must be true before promoting epoch");
        }
        requireConfirmation(approved, confirmText, "PROMOTE_DB_ONLY");
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException(
                    "approvalId must not be blank for PROMOTE_DB_ONLY");
        }
    }

    public long getExpectedEpoch() {
        return expectedEpoch;
    }

    public void setExpectedEpoch(long expectedEpoch) {
        this.expectedEpoch = expectedEpoch;
    }

    public long getSafeAuthorizedEnd() {
        return safeAuthorizedEnd;
    }

    public void setSafeAuthorizedEnd(long safeAuthorizedEnd) {
        this.safeAuthorizedEnd = safeAuthorizedEnd;
    }

    public boolean isEntryIsolated() {
        return entryIsolated;
    }

    public void setEntryIsolated(boolean entryIsolated) {
        this.entryIsolated = entryIsolated;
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
