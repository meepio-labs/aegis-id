package com.meepio.middleware.aegis.id.server.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Aegis ID REMOTE 服务配置。
 *
 * <p>默认关闭，避免把模块加入依赖后意外暴露数据面。开启时必须配置非空
 * Token，生产还需放在内网管理域并接入统一鉴权。</p>
 */
@ConfigurationProperties(prefix = "aegis.id.server")
public class AegisIdServerProperties {
    /** 是否开启数据面 API。 */
    private boolean enabled = false;

    /** 数据面访问 Token。 */
    private String token = "";

    /** 注册中心配置。 */
    private Registry registry = new Registry();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Registry getRegistry() {
        return registry;
    }

    public void setRegistry(Registry registry) {
        this.registry = registry == null ? new Registry() : registry;
    }

    /** 开启时的最小安全校验。 */
    public void validateForEnabled() {
        if (!enabled) {
            return;
        }
        if (token == null || token.trim().isEmpty()) {
            throw new IllegalStateException(
                    "aegis.id.server.token must not be blank when server is enabled");
        }
        registry.validate();
    }

    /** 注册中心配置。 */
    public static class Registry {
        /** 是否开启注册中心生命周期。 */
        private boolean enabled = false;

        /** 服务名。 */
        private String serviceName = "aegis-id-server";

        /** 实例 ID，留空时启动阶段自动生成 UUID。 */
        private String instanceId = "";

        /** 监听地址。 */
        private String host = "127.0.0.1";

        /** 监听端口。 */
        private int port = 8080;

        /** 协议：HTTP / HTTPS / GRPC。 */
        private String protocol = "HTTP";

        /** 服务版本。 */
        private String version = "1.0.0";

        /** 逻辑区域。 */
        private String region = "";

        /** 可用区。 */
        private String zone = "";

        /** 路由权重。 */
        private int weight = 100;

        /** 注册中心健康状态。 */
        private boolean healthy = true;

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

        public String getInstanceId() {
            return instanceId;
        }

        public void setInstanceId(String instanceId) {
            this.instanceId = instanceId;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getProtocol() {
            return protocol;
        }

        public void setProtocol(String protocol) {
            this.protocol = protocol;
        }

        public String getVersion() {
            return version;
        }

        public void setVersion(String version) {
            this.version = version;
        }

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }

        public String getZone() {
            return zone;
        }

        public void setZone(String zone) {
            this.zone = zone;
        }

        public int getWeight() {
            return weight;
        }

        public void setWeight(int weight) {
            this.weight = weight;
        }

        public boolean isHealthy() {
            return healthy;
        }

        public void setHealthy(boolean healthy) {
            this.healthy = healthy;
        }

        /** 校验注册元数据，避免启动后注册出无效实例。 */
        public void validate() {
            if (!enabled) {
                return;
            }
            if (serviceName == null || serviceName.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.server.registry.service-name must not be blank");
            }
            if (host == null || host.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.server.registry.host must not be blank");
            }
            if (port <= 0 || port > 65535) {
                throw new IllegalStateException(
                        "aegis.id.server.registry.port must be between 1 and 65535");
            }
            if (protocol == null || protocol.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.server.registry.protocol must not be blank");
            }
            if (version == null || version.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.server.registry.version must not be blank");
            }
            if (weight < 0) {
                throw new IllegalStateException(
                        "aegis.id.server.registry.weight must not be negative");
            }
        }
    }
}
