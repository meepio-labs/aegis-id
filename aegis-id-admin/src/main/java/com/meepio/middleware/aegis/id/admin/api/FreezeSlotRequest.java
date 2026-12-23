package com.meepio.middleware.aegis.id.admin.api;

/**
 * 冻结槽请求。
 *
 * <p>冻结是安全止血动作，不要求审批确认文本，但仍必须记录操作人和原因。
 * 冻结会停止授权和补段；已合法拆出的存量是否继续消费由运行策略决定。</p>
 */
public final class FreezeSlotRequest extends AdminOperationRequest {

    public void validate() {
        requireOperatorAndReason();
    }
}
