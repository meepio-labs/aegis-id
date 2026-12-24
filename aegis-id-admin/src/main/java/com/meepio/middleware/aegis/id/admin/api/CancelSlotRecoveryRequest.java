package com.meepio.middleware.aegis.id.admin.api;

/**
 * 取消 DB_ONLY 恢复会话的请求。
 *
 * <p>取消只作用于恢复前状态，不会自动恢复槽或开放 Redis 入口。槽保持
 * DB_ONLY，后续必须重新创建会话并重新申请审批。</p>
 */
public final class CancelSlotRecoveryRequest extends AdminOperationRequest {

    public void validate() {
        requireReason();
    }
}
