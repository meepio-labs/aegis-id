package com.meepio.middleware.aegis.id.client.transport;

/**
 * 最小 HTTP 响应模型。
 *
 * <p>{@code body} 只保留 UTF-8 文本。当前数据面响应是小型 JSON；二进制响应、
 * 流式响应和多部分响应不属于该 SPI 的目标范围。</p>
 */
public final class HttpResponse {
    /** HTTP 状态码。 */
    private final int status;

    /** UTF-8 解码后的响应体；空响应使用空字符串，不使用 null。 */
    private final String body;

    public HttpResponse(int status, String body) {
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("invalid http status: " + status);
        }
        this.status = status;
        this.body = body == null ? "" : body;
    }

    public int getStatus() {
        return status;
    }

    public String getBody() {
        return body;
    }
}
