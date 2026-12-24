package com.meepio.middleware.aegis.id.admin.api;

/**
 * 取消槽故障切换会话的请求。
 *
 * <p>取消只作用于提升前状态，不会自动恢复槽。是否 resume 需要另行走槽
 * 恢复审批，避免一次取消悄悄重新开放旧入口。</p>
 */
public final class CancelSlotFailoverRequest extends AdminOperationRequest {

    public void validate() {
        requireReason();
    }
}
