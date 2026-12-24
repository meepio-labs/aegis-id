package com.meepio.middleware.aegis.id.admin.recovery;

/**
 * 新 Redis bucket 就绪探测结果。
 *
 * <p>verified=false 表示目标 bucket 尚未准备好；会话必须停留在 CREATED。
 * bucket 必须与命令中的声明完全一致，防止操作员误填另一个槽的 bucket。</p>
 */
public final class RedisRecoveryReadinessResult {

    /** 可审计的探测证据，例如探测命令 ID或初始化工单号。 */
    private final String evidence;

    /** 适配器实际验证到的 Redis bucket。 */
    private final String verifiedBucket;

    /** 是否独立确认新 bucket 当前可用。 */
    private final boolean verified;

    public RedisRecoveryReadinessResult(String evidence,
                                        String verifiedBucket,
                                        boolean verified) {
        this.evidence = evidence;
        this.verifiedBucket = verifiedBucket;
        this.verified = verified;
    }

    public String getEvidence() {
        return evidence;
    }

    public String getVerifiedBucket() {
        return verifiedBucket;
    }

    public boolean isVerified() {
        return verified;
    }
}
