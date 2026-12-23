package com.meepio.middleware.aegis.id.registry;

import java.util.Objects;

/**
 * Aegis ID 服务实例的中性描述。
 *
 * <p>该模型只描述服务发现所需字段，不复用任何注册中心 SDK 的原生类型。
 * 这样注册中心协议变化时，只需要调整独立适配模块，不会影响发号核心。</p>
 */
public final class ServiceInstanceInfo {
    /** 服务名，例如 {@code aegis-id-server}。 */
    private final String serviceName;

    /** 实例唯一 ID，用于注册、反注册和故障标记。 */
    private final String instanceId;

    /** 服务监听地址。 */
    private final String host;

    /** 服务监听端口。 */
    private final int port;

    /** 访问协议：HTTP / HTTPS / GRPC。 */
    private final String protocol;

    /** 服务代码版本，用于灰度和平滑升级。 */
    private final String version;

    /** 逻辑区域，用于就近路由。 */
    private final String region;

    /** 可用区或机房单元，用于故障隔离。 */
    private final String zone;

    /** 路由权重，由选择策略解释。 */
    private final int weight;

    /** 注册中心健康状态；最终可用性仍以调用结果和主动健康检查为准。 */
    private final boolean healthy;

    private ServiceInstanceInfo(Builder builder) {
        this.serviceName = builder.serviceName;
        this.instanceId = builder.instanceId;
        this.host = builder.host;
        this.port = builder.port;
        this.protocol = builder.protocol;
        this.version = builder.version;
        this.region = builder.region;
        this.zone = builder.zone;
        this.weight = builder.weight;
        this.healthy = builder.healthy;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String getServiceName() {
        return serviceName;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getProtocol() {
        return protocol;
    }

    public String getVersion() {
        return version;
    }

    public String getRegion() {
        return region;
    }

    public String getZone() {
        return zone;
    }

    public int getWeight() {
        return weight;
    }

    public boolean isHealthy() {
        return healthy;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ServiceInstanceInfo)) {
            return false;
        }
        ServiceInstanceInfo other = (ServiceInstanceInfo) obj;
        return Objects.equals(serviceName, other.serviceName)
                && Objects.equals(instanceId, other.instanceId)
                && Objects.equals(host, other.host)
                && port == other.port
                && Objects.equals(protocol, other.protocol)
                && Objects.equals(version, other.version)
                && Objects.equals(region, other.region)
                && Objects.equals(zone, other.zone)
                && weight == other.weight
                && healthy == other.healthy;
    }

    @Override
    public int hashCode() {
        return Objects.hash(serviceName, instanceId, host, port, protocol,
                version, region, zone, weight, healthy);
    }

    @Override
    public String toString() {
        return "ServiceInstanceInfo{" +
                "serviceName='" + serviceName + '\'' +
                ", instanceId='" + instanceId + '\'' +
                ", host='" + host + '\'' +
                ", port=" + port +
                ", protocol='" + protocol + '\'' +
                ", version='" + version + '\'' +
                ", region='" + region + '\'' +
                ", zone='" + zone + '\'' +
                ", weight=" + weight +
                ", healthy=" + healthy +
                '}';
    }

    /** Builder，避免大构造器参数错位。 */
    public static final class Builder {
        private String serviceName;
        private String instanceId;
        private String host;
        private int port;
        private String protocol = "HTTP";
        private String version = "1.0.0";
        private String region = "";
        private String zone = "";
        private int weight = 100;
        private boolean healthy = true;

        public Builder serviceName(String serviceName) {
            this.serviceName = serviceName;
            return this;
        }

        public Builder instanceId(String instanceId) {
            this.instanceId = instanceId;
            return this;
        }

        public Builder host(String host) {
            this.host = host;
            return this;
        }

        public Builder port(int port) {
            this.port = port;
            return this;
        }

        public Builder protocol(String protocol) {
            this.protocol = protocol;
            return this;
        }

        public Builder version(String version) {
            this.version = version;
            return this;
        }

        public Builder region(String region) {
            this.region = region;
            return this;
        }

        public Builder zone(String zone) {
            this.zone = zone;
            return this;
        }

        public Builder weight(int weight) {
            this.weight = weight;
            return this;
        }

        public Builder healthy(boolean healthy) {
            this.healthy = healthy;
            return this;
        }

        public ServiceInstanceInfo build() {
            if (serviceName == null || serviceName.trim().isEmpty()) {
                throw new IllegalArgumentException("serviceName must not be blank");
            }
            if (instanceId == null || instanceId.trim().isEmpty()) {
                throw new IllegalArgumentException("instanceId must not be blank");
            }
            if (host == null || host.trim().isEmpty()) {
                throw new IllegalArgumentException("host must not be blank");
            }
            if (port <= 0 || port > 65535) {
                throw new IllegalArgumentException("port must be between 1 and 65535");
            }
            if (protocol == null || protocol.trim().isEmpty()) {
                throw new IllegalArgumentException("protocol must not be blank");
            }
            if (version == null || version.trim().isEmpty()) {
                throw new IllegalArgumentException("version must not be blank");
            }
            if (region == null) {
                region = "";
            }
            if (zone == null) {
                zone = "";
            }
            if (weight < 0) {
                throw new IllegalArgumentException("weight must not be negative");
            }
            return new ServiceInstanceInfo(this);
        }
    }
}
