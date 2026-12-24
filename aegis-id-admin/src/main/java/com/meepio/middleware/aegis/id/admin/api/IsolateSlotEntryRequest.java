package com.meepio.middleware.aegis.id.admin.api;

/**
 * 登记并验证旧入口隔离证据的请求。
 *
 * <p>evidence 必须是可审计的物理动作证据，例如代理变更单号、ACL 变更 ID
 * 或实例下线记录。confirmedFrontier 是隔离器能确认的入口前沿，可选。</p>
 */
public final class IsolateSlotEntryRequest extends AdminOperationRequest {

    /** 物理隔离证据，不允许为空。 */
    private String evidence;

    /** 隔离器确认的入口前沿；可为 null。 */
    private Long confirmedFrontier;

    public void validate() {
        requireReason();
        if (isBlank(evidence)) {
            throw new IllegalArgumentException(
                    "isolation evidence must not be blank");
        }
        if (confirmedFrontier != null && confirmedFrontier < 0) {
            throw new IllegalArgumentException(
                    "confirmedFrontier must not be negative");
        }
    }

    public String getEvidence() {
        return evidence;
    }

    public void setEvidence(String evidence) {
        this.evidence = evidence;
    }

    public Long getConfirmedFrontier() {
        return confirmedFrontier;
    }

    public void setConfirmedFrontier(Long confirmedFrontier) {
        this.confirmedFrontier = confirmedFrontier;
    }
}
