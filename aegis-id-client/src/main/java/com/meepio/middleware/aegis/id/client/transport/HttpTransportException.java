package com.meepio.middleware.aegis.id.client.transport;

/**
 * HTTP 传输异常。
 *
 * <p>{@code requestDelivered} 是安全重试的关键字段：</p>
 * <ul>
 *   <li>false：连接尚未建立或 URL 无效，可证明请求未送达；</li>
 *   <li>true：已建立连接、读响应失败或响应体超限，请求可能已经送达，
 *       自动重试可能造成服务端生成两个 ID。</li>
 * </ul>
 */
public final class HttpTransportException extends RuntimeException {
    /** 请求是否已经送达或无法证明未送达。 */
    private final boolean requestDelivered;

    public HttpTransportException(String message, boolean requestDelivered) {
        super(message);
        this.requestDelivered = requestDelivered;
    }

    public HttpTransportException(String message, boolean requestDelivered,
            Throwable cause) {
        super(message, cause);
        this.requestDelivered = requestDelivered;
    }

    public boolean isRequestDelivered() {
        return requestDelivered;
    }
}
