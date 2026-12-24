package com.meepio.middleware.aegis.id.admin.failover;

/**
 * 入口隔离管理器的执行结果。
 *
 * <p>verified=false 表示物理入口尚未确认关闭，编排必须停在 FROZEN，
 * 不能进入安全前沿收集和 epoch 提升。</p>
 */
public final class SlotEntryIsolationResult {

    /** 隔离动作的唯一证据，写入会话供审计和恢复使用。 */
    private final String evidence;

    /** 隔离器确认的入口前沿；可为 null，表示没有额外可确认前沿。 */
    private final Long confirmedFrontier;

    /** 是否已验证旧入口确实不会再接受补段或安装请求。 */
    private final boolean verified;

    public SlotEntryIsolationResult(String evidence, Long confirmedFrontier,
                                    boolean verified) {
        this.evidence = evidence;
        this.confirmedFrontier = confirmedFrontier;
        this.verified = verified;
    }

    public String getEvidence() {
        return evidence;
    }

    public Long getConfirmedFrontier() {
        return confirmedFrontier;
    }

    public boolean isVerified() {
        return verified;
    }
}
