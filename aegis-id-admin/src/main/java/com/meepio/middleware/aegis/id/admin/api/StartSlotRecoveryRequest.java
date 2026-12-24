package com.meepio.middleware.aegis.id.admin.api;

/**
 * 开始 DB_ONLY 槽恢复编排的请求。
 *
 * <p>expectedEpoch 与 expectedRouteVersion 必须来自操作员刚读取的权威
 * 状态；服务端会重新校验，避免把恢复证据绑定到旧路由身份。newRedisBucket
 * 只是声明，后续必须由 Redis 就绪适配器独立验证。</p>
 */
public final class StartSlotRecoveryRequest extends AdminOperationRequest {

    /** 操作员认为的当前 DB_ONLY epoch。 */
    private long expectedEpoch;

    /** 操作员认为的当前 DB_ONLY routeVersion。 */
    private long expectedRouteVersion;

    /** 操作员声明的新 Redis bucket；不是就绪证明。 */
    private String newRedisBucket;

    public void validate() {
        requireReason();
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException(
                    "expectedEpoch must not be negative");
        }
        if (expectedRouteVersion < 0) {
            throw new IllegalArgumentException(
                    "expectedRouteVersion must not be negative");
        }
        if (isBlank(newRedisBucket)) {
            throw new IllegalArgumentException(
                    "newRedisBucket must not be blank");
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
}
