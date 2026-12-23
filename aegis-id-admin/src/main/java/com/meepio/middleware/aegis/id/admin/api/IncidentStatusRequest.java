package com.meepio.middleware.aegis.id.admin.api;

/**
 * 事件接手或关闭请求。
 *
 * <p>reason 是事件时间线的一部分，必须写明操作依据。例如接手时说明故障
 * 单号，关闭时说明根因、已执行的审批单和业务侧补偿结论。操作人来自服务端
 * 认证主体，不能由请求体声明。</p>
 */
public final class IncidentStatusRequest extends AdminOperationRequest {

    public void validate() {
        requireReason();
    }
}
