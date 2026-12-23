package com.meepio.middleware.aegis.id.client.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Aegis ID 客户端配置。
 *
 * <p>{@code mode} 决定业务应用的接入形态，必须随发布修改，不支持运行时热切换：</p>
 * <ul>
 *   <li>LOCAL：业务应用内嵌 SDK，直接消费 JVM 双缓冲；</li>
 *   <li>REMOTE：业务应用只调用独立发号服务，不直接访问 DB / Redis。</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "aegis.id.client")
public class AegisIdClientProperties {
    /** 客户端形态：LOCAL / REMOTE。 */
    private String mode = "LOCAL";

    /** REMOTE 客户端配置。 */
    private Remote remote = new Remote();

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public Remote getRemote() {
        return remote;
    }

    public void setRemote(Remote remote) {
        this.remote = remote == null ? new Remote() : remote;
    }

    /** REMOTE 模式开启时执行最小配置校验。 */
    public void validateForRemote() {
        if (mode == null || mode.trim().isEmpty()) {
            throw new IllegalStateException("aegis.id.client.mode must not be blank");
        }
        if (!"REMOTE".equalsIgnoreCase(mode.trim())) {
            throw new IllegalStateException(
                    "aegis.id.client.mode must be REMOTE to enable remote client");
        }
        remote.validateForEnabled();
    }

    /**
     * REMOTE 客户端配置。
     */
    public static class Remote {
        /**
         * 是否创建 REMOTE 客户端。
         *
         * <p>默认 true。因为外层自动装配仅在 {@code aegis.id.client.mode=REMOTE}
         * 时生效，所以 LOCAL 应用不会创建远程客户端。</p>
         */
        private boolean enabled = true;

        /** 服务发现中的目标服务名。 */
        private String serviceName = "aegis-id-server";

        /** 数据面 Token，不允许为空。 */
        private String token = "";

        /** TCP 连接超时，毫秒。 */
        private int connectTimeoutMillis = 1000;

        /** 响应读取超时，毫秒。 */
        private int readTimeoutMillis = 1000;

        /**
         * 最大尝试次数。
         *
         * <p>只用于连接阶段失败后的换端点重试；读超时和 HTTP 响应错误不会
         * 自动重试，因为 next-id 请求不是幂等请求。</p>
         */
        private int maxAttempts = 1;

        /** 单个 HTTP 响应最大字节数，防止异常网关造成内存放大。 */
        private int maxResponseBytes = 64 * 1024;

        /** 默认轮询选择器的失败冷却时间，毫秒；0 表示不冷却。 */
        private long failureCooldownMillis = 5000L;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getServiceName() {
            return serviceName;
        }

        public void setServiceName(String serviceName) {
            this.serviceName = serviceName;
        }

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public int getConnectTimeoutMillis() {
            return connectTimeoutMillis;
        }

        public void setConnectTimeoutMillis(int connectTimeoutMillis) {
            this.connectTimeoutMillis = connectTimeoutMillis;
        }

        public int getReadTimeoutMillis() {
            return readTimeoutMillis;
        }

        public void setReadTimeoutMillis(int readTimeoutMillis) {
            this.readTimeoutMillis = readTimeoutMillis;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public int getMaxResponseBytes() {
            return maxResponseBytes;
        }

        public void setMaxResponseBytes(int maxResponseBytes) {
            this.maxResponseBytes = maxResponseBytes;
        }

        public long getFailureCooldownMillis() {
            return failureCooldownMillis;
        }

        public void setFailureCooldownMillis(long failureCooldownMillis) {
            this.failureCooldownMillis = failureCooldownMillis;
        }

        /** 校验 REMOTE 必填和数值边界。 */
        void validateForEnabled() {
            if (!enabled) {
                return;
            }
            if (serviceName == null || serviceName.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.service-name must not be blank");
            }
            if (token == null || token.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.token must not be blank");
            }
            if (connectTimeoutMillis <= 0) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.connect-timeout-millis must be positive");
            }
            if (readTimeoutMillis <= 0) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.read-timeout-millis must be positive");
            }
            if (maxAttempts <= 0) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.max-attempts must be positive");
            }
            if (maxResponseBytes <= 0) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.max-response-bytes must be positive");
            }
            if (failureCooldownMillis < 0) {
                throw new IllegalStateException(
                        "aegis.id.client.remote.failure-cooldown-millis must not be negative");
            }
        }
    }
}
