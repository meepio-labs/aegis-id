package com.meepio.middleware.aegis.id.admin.api;

/**
 * 管理写操作响应。
 *
 * <p>result 是底层控制面返回的领域对象；operationId 可用于在审计记录中
 * 查询该动作的执行轨迹。</p>
 */
public final class AdminOperationResponse<T> {

    /** 服务端生成的审计操作 ID。 */
    private final String operationId;

    /** 操作结果状态，当前成功时为 SUCCESS。 */
    private final String status;

    /** 底层服务返回值。 */
    private final T result;

    public AdminOperationResponse(String operationId, String status, T result) {
        this.operationId = operationId;
        this.status = status;
        this.result = result;
    }

    public String getOperationId() {
        return operationId;
    }

    public String getStatus() {
        return status;
    }

    public T getResult() {
        return result;
    }
}
