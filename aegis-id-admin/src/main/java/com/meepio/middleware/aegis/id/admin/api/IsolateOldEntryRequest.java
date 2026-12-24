package com.meepio.middleware.aegis.id.admin.api;

/**
 * 隔离旧 DB_ONLY 入口的请求。
 *
 * <p>evidence 必须是可审计的物理动作证据，例如代理路由关闭单、ACL 变更
 * 或旧连接封禁记录。该字段只是隔离命令输入，最终是否通过由隔离适配器
 * isolate + verify 两次判断。</p>
 */
public final class IsolateOldEntryRequest extends AdminOperationRequest {

    /** 物理隔离证据，不允许为空。 */
    private String evidence;

    public void validate() {
        requireReason();
        if (isBlank(evidence)) {
            throw new IllegalArgumentException(
                    "old entry isolation evidence must not be blank");
        }
    }

    public String getEvidence() {
        return evidence;
    }

    public void setEvidence(String evidence) {
        this.evidence = evidence;
    }
}
