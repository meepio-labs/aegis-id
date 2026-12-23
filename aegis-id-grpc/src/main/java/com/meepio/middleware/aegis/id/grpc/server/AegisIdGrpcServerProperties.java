package com.meepio.middleware.aegis.id.grpc.server;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * gRPC 数据面服务端配置。
 *
 * <p>默认关闭。开启时必须配置非空 Token；可选择真实端口或 in-process 名称，
 * in-process 只用于测试和单进程集成，不应在生产配置。</p>
 */
@ConfigurationProperties(prefix = "aegis.id.grpc.server")
public class AegisIdGrpcServerProperties {
    /** 是否开启 gRPC 数据面。 */
    private boolean enabled = false;

    /** gRPC 监听端口；in-process-name 非空时忽略该值。 */
    private int port = 9090;

    /** in-process Server 名称，非空时使用进程内传输，主要用于测试。 */
    private String inProcessName = "";

    /** 数据面 Token，不允许为空。 */
    private String token = "";

    /** 优雅停机等待时间，单位毫秒。 */
    private long shutdownGraceMillis = 5000L;

    /** 单请求最大入站消息字节数。 */
    private int maxInboundMessageSize = 4 * 1024 * 1024;

    /** 开启时的最小配置校验。 */
    public void validateForEnabled() {
        if (!enabled) {
            return;
        }
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException(
                    "aegis.id.grpc.server.token must not be blank when enabled");
        }
        if ((inProcessName == null || inProcessName.trim().isEmpty())
                && (port <= 0 || port > 65535)) {
            throw new IllegalStateException(
                    "aegis.id.grpc.server.port must be between 1 and 65535");
        }
        if (shutdownGraceMillis <= 0) {
            throw new IllegalStateException(
                    "aegis.id.grpc.server.shutdown-grace-millis must be positive");
        }
        if (maxInboundMessageSize <= 0) {
            throw new IllegalStateException(
                    "aegis.id.grpc.server.max-inbound-message-size must be positive");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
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

    public long getShutdownGraceMillis() {
        return shutdownGraceMillis;
    }

    public void setShutdownGraceMillis(long shutdownGraceMillis) {
        this.shutdownGraceMillis = shutdownGraceMillis;
    }

    public int getMaxInboundMessageSize() {
        return maxInboundMessageSize;
    }

    public void setMaxInboundMessageSize(int maxInboundMessageSize) {
        this.maxInboundMessageSize = maxInboundMessageSize;
    }
}
