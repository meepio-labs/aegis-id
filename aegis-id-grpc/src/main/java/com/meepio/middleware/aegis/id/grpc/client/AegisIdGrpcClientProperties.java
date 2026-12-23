package com.meepio.middleware.aegis.id.grpc.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * gRPC 客户端配置。
 *
 * <p>默认关闭。开启时必须提供 target 或 in-process-name 其中之一，且 Token
 * 不允许为空。target 支持 gRPC 标准 name resolver 语法，例如
 * {@code 127.0.0.1:9090} 或 {@code dns:///aegis-id-server:9090}。</p>
 */
@ConfigurationProperties(prefix = "aegis.id.grpc.client")
public class AegisIdGrpcClientProperties {
    /** 是否开启 gRPC 客户端。 */
    private boolean enabled = false;

    /** gRPC 目标地址或 name resolver target。 */
    private String target = "";

    /** in-process Channel 名称，主要用于测试。 */
    private String inProcessName = "";

    /** 数据面 Token。 */
    private String token = "";

    /** 单次调用 Deadline，单位毫秒。 */
    private long deadlineMillis = 1000L;

    /** 单请求最大入站消息字节数。 */
    private int maxInboundMessageSize = 4 * 1024 * 1024;

    /** 非 in-process 传输是否使用明文；生产建议接入 TLS 或 mTLS。 */
    private boolean plaintext = true;

    /** 开启时的最小配置校验。 */
    public void validateForEnabled() {
        if (!enabled) {
            return;
        }
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException(
                    "aegis.id.grpc.client.token must not be blank when enabled");
        }
        boolean hasTarget = target != null && !target.trim().isEmpty();
        boolean hasInProcess = inProcessName != null
                && !inProcessName.trim().isEmpty();
        if (hasTarget == hasInProcess) {
            throw new IllegalStateException(
                    "set exactly one of aegis.id.grpc.client.target and "
                            + "aegis.id.grpc.client.in-process-name");
        }
        if (deadlineMillis <= 0) {
            throw new IllegalStateException(
                    "aegis.id.grpc.client.deadline-millis must be positive");
        }
        if (maxInboundMessageSize <= 0) {
            throw new IllegalStateException(
                    "aegis.id.grpc.client.max-inbound-message-size must be positive");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getTarget() {
        return target;
    }

    public void setTarget(String target) {
        this.target = target;
    }

    public String getInProcessName() {
        return inProcessName;
    }

    public void setInProcessName(String inProcessName) {
        this.inProcessName = inProcessName;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public long getDeadlineMillis() {
        return deadlineMillis;
    }

    public void setDeadlineMillis(long deadlineMillis) {
        this.deadlineMillis = deadlineMillis;
    }

    public int getMaxInboundMessageSize() {
        return maxInboundMessageSize;
    }

    public void setMaxInboundMessageSize(int maxInboundMessageSize) {
        this.maxInboundMessageSize = maxInboundMessageSize;
    }

    public boolean isPlaintext() {
        return plaintext;
    }

    public void setPlaintext(boolean plaintext) {
        this.plaintext = plaintext;
    }
}
