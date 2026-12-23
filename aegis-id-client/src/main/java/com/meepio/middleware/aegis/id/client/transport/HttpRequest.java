package com.meepio.middleware.aegis.id.client.transport;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 最小 HTTP 请求模型。
 *
 * <p>当前客户端只支持 GET，不建模请求体、Cookie、表单和文件上传，避免把
 * 传输 SPI 做成第二个通用 HTTP 客户端。业务方需要接入公司统一网关时，实现
 * {@link HttpTransport} 即可复用整套注册中心选择与安全重试语义。</p>
 */
public final class HttpRequest {
    /** HTTP 方法，当前只允许 GET。 */
    private final String method;

    /** 完整 URL，已经完成路径编码。 */
    private final String url;

    /** 请求头，保持插入顺序，便于测试和诊断。 */
    private final Map<String, String> headers;

    /** TCP 连接超时，毫秒。 */
    private final int connectTimeoutMillis;

    /** 响应读取超时，毫秒。 */
    private final int readTimeoutMillis;

    private HttpRequest(Builder builder) {
        this.method = builder.method;
        this.url = builder.url;
        this.headers = Collections.unmodifiableMap(
                new LinkedHashMap<String, String>(builder.headers));
        this.connectTimeoutMillis = builder.connectTimeoutMillis;
        this.readTimeoutMillis = builder.readTimeoutMillis;
    }

    public static Builder get(String url) {
        return new Builder("GET", url);
    }

    public String getMethod() {
        return method;
    }

    public String getUrl() {
        return url;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public int getConnectTimeoutMillis() {
        return connectTimeoutMillis;
    }

    public int getReadTimeoutMillis() {
        return readTimeoutMillis;
    }

    /** Builder，用于强制请求在构建时完成参数校验。 */
    public static final class Builder {
        private final String method;
        private final String url;
        private final Map<String, String> headers =
                new LinkedHashMap<String, String>();
        private int connectTimeoutMillis;
        private int readTimeoutMillis;

        private Builder(String method, String url) {
            if (method == null || method.trim().isEmpty()) {
                throw new IllegalArgumentException("method must not be blank");
            }
            if (url == null || url.trim().isEmpty()) {
                throw new IllegalArgumentException("url must not be blank");
            }
            this.method = method;
            this.url = url;
        }

        public Builder header(String name, String value) {
            if (name == null || name.trim().isEmpty()) {
                throw new IllegalArgumentException("header name must not be blank");
            }
            if (value == null) {
                throw new IllegalArgumentException("header value must not be null");
            }
            headers.put(name, value);
            return this;
        }

        public Builder connectTimeoutMillis(int connectTimeoutMillis) {
            this.connectTimeoutMillis = connectTimeoutMillis;
            return this;
        }

        public Builder readTimeoutMillis(int readTimeoutMillis) {
            this.readTimeoutMillis = readTimeoutMillis;
            return this;
        }

        public HttpRequest build() {
            if (connectTimeoutMillis <= 0) {
                throw new IllegalArgumentException(
                        "connectTimeoutMillis must be positive");
            }
            if (readTimeoutMillis <= 0) {
                throw new IllegalArgumentException(
                        "readTimeoutMillis must be positive");
            }
            return new HttpRequest(this);
        }
    }
}
