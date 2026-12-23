package com.meepio.middleware.aegis.id.client;

/**
 * REMOTE 客户端统一异常。
 *
 * <p>异常会保留实例 ID、HTTP 状态码和原始响应片段，帮助值班人员判断是
 * 注册中心、网络、鉴权、服务端协议还是响应解析问题。异常本身不代表服务端
 * 是否已经发出 ID；调用方不得在未定义补偿语义时盲目重试。</p>
 */
public class RemoteAegisIdClientException extends RuntimeException {
    /** 出问题的服务实例 ID，可能为空表示尚未选中实例。 */
    private final String instanceId;

    /** HTTP 状态码；0 表示请求没有拿到 HTTP 状态。 */
    private final int httpStatus;

    /** 是否确定请求已经送达服务端；false 只代表未证明送达，不代表一定未送达。 */
    private final boolean requestDelivered;

    public RemoteAegisIdClientException(String message, String instanceId,
            int httpStatus, boolean requestDelivered) {
        super(message);
        this.instanceId = instanceId;
        this.httpStatus = httpStatus;
        this.requestDelivered = requestDelivered;
    }

    public RemoteAegisIdClientException(String message, String instanceId,
            int httpStatus, boolean requestDelivered, Throwable cause) {
        super(message, cause);
        this.instanceId = instanceId;
        this.httpStatus = httpStatus;
        this.requestDelivered = requestDelivered;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    /**
     * 是否已经证明请求送达。
     *
     * <p>只有 HTTP 层明确收到响应或读响应阶段失败时才返回 true。连接失败返回
     * false，客户端可以用它决定是否进行一次安全换端点重试。</p>
     */
    public boolean isRequestDelivered() {
        return requestDelivered;
    }
}
