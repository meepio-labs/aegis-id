package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.config.AegisIdBackend;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Aegis ID Spring Boot 配置入口。
 *
 * <p>这些配置描述的是“进程本地行为”和默认组件创建方式，而不是 DB 中的场景
 * 契约。场景的 mode、layout 等关键字段在创建时已经被冻结，运行期配置只用于
 * SDK 初始化、领段批量和故障恢复，不能覆盖场景契约。</p>
 */
@ConfigurationProperties(prefix = "aegis.id")
public class AegisIdProperties {
    /** 发号模式：UNIQUE_TREND 或 STRICT_CONTIGUOUS。当前分层实现只支持 UNIQUE_TREND。 */
    private IdMode mode = IdMode.UNIQUE_TREND;

    /** ID 位宽版本。V1 为 8 bit slot + 55 bit sequence，最高位固定为 0。 */
    private IdLayout layout = IdLayout.V1_SLOT8_SEQ55;

    /** 新槽初始 sequence。真实生产 DB 授权会显式推进该值，不允许回退。 */
    private long initialLocalSeq = 0L;

    /** 场景 owner 应用名，用于授权审计和 fencing 判断。 */
    private String ownerApp = "default";

    /**
     * 进程使用的后端。
     *
     * <p>MEMORY 仅用于本地演示和测试；MYBATIS_REDIS 为生产分层模式。</p>
     */
    private AegisIdBackend backend = AegisIdBackend.MEMORY;

    /** JVM 每次向 Redis 领取的小批数量，建议几十到几千，避免热路径打 DB。 */
    private int allocBatchSize = 100;

    /** 消费者实例标识，用于区分不同 JVM 的本地意图文件和观测数据。 */
    private String consumer = "default";

    /**
     * 本地意图文件目录。
     *
     * <p>range_id 与 alloc_id 都必须在请求发出前先落盘，才能在超时或进程重启后
     * 用原 ID 恢复。默认目录位于系统临时目录，生产建议显式指定稳定磁盘路径。</p>
     */
    private String intentDirectory;

    /** Redis 连接配置，仅在 MYBATIS_REDIS 后端且未提供自定义执行器时生效。 */
    private Redis redis = new Redis();

    /**
     * 健康检查配置。
     *
     * <p>健康检查只做只读探测，绝不调用 nextId 消耗号码。若配置了 sceneId
     * 和 slotId，会读取 DB 槽状态与 Redis 安装状态；未配置时只报告进程内
     * 装配信息，适合本地开发或尚未初始化的场景。</p>
     */
    private Health health = new Health();

    /**
     * 定时对账配置。
     *
     * <p>默认关闭，原因是 LOCAL SDK 形态下每个业务实例都可能引入 starter；
     * 如果默认开启，同一个 scene + slot 会被大量业务实例重复对账，放大 DB
     * 和 Redis 压力。生产建议只在少量控制面实例或后续 REMOTE 服务中开启。</p>
     */
    private Reconciliation reconciliation = new Reconciliation();

    public IdMode getMode() {
        return mode;
    }

    public void setMode(IdMode mode) {
        this.mode = mode;
    }

    public IdLayout getLayout() {
        return layout;
    }

    public void setLayout(IdLayout layout) {
        this.layout = layout;
    }

    public long getInitialLocalSeq() {
        return initialLocalSeq;
    }

    public void setInitialLocalSeq(long initialLocalSeq) {
        this.initialLocalSeq = initialLocalSeq;
    }

    public String getOwnerApp() {
        return ownerApp;
    }

    public void setOwnerApp(String ownerApp) {
        this.ownerApp = ownerApp;
    }

    public AegisIdBackend getBackend() {
        return backend;
    }

    public void setBackend(AegisIdBackend backend) {
        this.backend = backend;
    }

    public int getAllocBatchSize() {
        return allocBatchSize;
    }

    public void setAllocBatchSize(int allocBatchSize) {
        this.allocBatchSize = allocBatchSize;
    }

    public String getConsumer() {
        return consumer;
    }

    public void setConsumer(String consumer) {
        this.consumer = consumer;
    }

    public String getIntentDirectory() {
        return intentDirectory;
    }

    public void setIntentDirectory(String intentDirectory) {
        this.intentDirectory = intentDirectory;
    }

    public Redis getRedis() {
        return redis;
    }

    public void setRedis(Redis redis) {
        this.redis = redis == null ? new Redis() : redis;
    }

    public Health getHealth() {
        return health;
    }

    public void setHealth(Health health) {
        this.health = health == null ? new Health() : health;
    }

    public Reconciliation getReconciliation() {
        return reconciliation;
    }

    public void setReconciliation(Reconciliation reconciliation) {
        this.reconciliation = reconciliation == null
                ? new Reconciliation() : reconciliation;
    }

    Path defaultIntentDirectory() {
        String configured = intentDirectory == null || intentDirectory.trim().isEmpty()
                ? System.getProperty("java.io.tmpdir") + "/aegis-id-intents/" + consumer
                : intentDirectory;
        return Paths.get(configured);
    }

    AegisIdSettings toSettings() {
        AegisIdSettings settings = new AegisIdSettings();
        settings.setMode(mode);
        settings.setLayout(layout);
        settings.setInitialLocalSeq(initialLocalSeq);
        settings.setOwnerApp(ownerApp);
        settings.setBackend(backend);
        settings.setAllocBatchSize(allocBatchSize);
        settings.setConsumer(consumer);
        return settings;
    }

    /**
     * Redis 连接参数。
     *
     * <p>Aegis ID 默认创建无第三方依赖的 Socket + RESP 执行器。如果宿主应用
     * 已经提供 {@code RedisScriptExecutor} Bean，则本节配置不会生效，自动装配
     * 会优先使用宿主实现，便于接入连接池、Jedis、Lettuce 或公司统一 Redis SDK。</p>
     */
    public static class Redis {
        /**
         * Redis 拓扑类型。
         *
         * <p>使用枚举可以在配置绑定阶段暴露拼写错误。SINGLE 兼容历史
         * host / port 配置；CLUSTER 与 SENTINEL 使用 nodes 列表。</p>
         */
        public enum RedisTopology {
            /** 单机 Redis，使用 host + port 建连。 */
            SINGLE,
            /** Redis Cluster，使用 nodes 种子节点，database 必须为 0。 */
            CLUSTER,
            /** Redis Sentinel，nodes 表示哨兵地址并显式指定 master。 */
            SENTINEL
        }

        /**
         * Redis 客户端类型。
         *
         * <p>可选值 socket / jedis / lettuce / redisson。默认 socket 使用内置
         * 短连接 RESP 执行器；选择其他值时必须同时引入对应适配器模块，
         * 否则容器会因为缺少 RedisScriptExecutor 而启动失败。</p>
         */
        private String client = "socket";

        /**
         * Redis 拓扑类型，默认 SINGLE。
         *
         * <p>内置 socket 执行器只支持 SINGLE；选择 CLUSTER / SENTINEL 时
         * 必须引入 Jedis / Lettuce / Redisson 适配器或自定义执行器。</p>
         */
        private RedisTopology topology = RedisTopology.SINGLE;

        /** Redis 主机名或 IP，默认连接本机单实例。 */
        private String host = "127.0.0.1";

        /** Redis 端口。 */
        private int port = 6379;

        /** Redis 密码；为空表示无密码，不发送 AUTH。 */
        private String password;

        /** Redis 逻辑库编号；0 表示不发送 SELECT。 */
        private int database = 0;

        /** TCP 连接超时时间，单位毫秒。 */
        private int connectTimeoutMillis = 2000;

        /** Redis 响应读取超时时间，单位毫秒。 */
        private int readTimeoutMillis = 2000;

        /**
         * Cluster 节点或 Sentinel 节点列表，格式为 host:port。
         *
         * <p>SINGLE 模式不读取该字段。CLUSTER 至少需要一个种子节点，
         * 客户端会继续发现完整拓扑；SENTINEL 至少需要一个哨兵节点，
         * master 由 {@link #sentinelMaster} 指定。</p>
         */
        private List<String> nodes = new ArrayList<String>();

        /**
         * Sentinel master 名称。
         *
         * <p>这是 Sentinel 侧配置的逻辑名称（例如 mymaster），不是主机名或
         * IP。SENTINEL 模式必填。</p>
         */
        private String sentinelMaster;

        /**
         * Sentinel 节点密码。
         *
         * <p>Redis 数据节点密码仍使用 {@link #password}。部分哨兵进程启用
         * 独立 ACL，此时才需要配置该字段；为空表示哨兵无密码。</p>
         */
        private String sentinelPassword;

        /**
         * Cluster 命令重试次数，仅 CLUSTER 模式生效。
         *
         * <p>该值只控制客户端在拓扑重定向 / 节点切换时的命令重试次数。
         * alloc_id 的幂等恢复仍必须复用原 ID，不能靠增加重试次数换新 ID
         * 重新领段。</p>
         */
        private int clusterMaxAttempts = 5;

        /**
         * 连接池配置。
         *
         * <p>该配置只影响自动创建的客户端：Jedis 使用全部字段；
         * Redisson 使用 maxTotal 和 minIdle；Lettuce 默认使用共享单连接，
         * 不消费该配置。宿主连接资源不受影响。</p>
         */
        private Pool pool = new Pool();

        /**
         * 校验 Redis 连接配置。
         *
         * <p>在创建客户端前调用，尽早暴露 client 拼写错误和非法连接参数，
         * 避免第一次补段时才发现配置不可用。</p>
         */
        public void validate() {
            if (!"socket".equals(client) && !"jedis".equals(client)
                    && !"lettuce".equals(client) && !"redisson".equals(client)) {
                throw new IllegalArgumentException(
                        "aegis.id.redis.client must be socket/jedis/lettuce/redisson");
            }
            if (database < 0) {
                throw new IllegalArgumentException(
                        "aegis.id.redis.database must not be negative");
            }
            if (connectTimeoutMillis <= 0 || readTimeoutMillis <= 0) {
                throw new IllegalArgumentException(
                        "aegis.id.redis timeouts must be positive");
            }
            pool.validate();

            // SINGLE 沿用历史 host / port；CLUSTER / SENTINEL 统一改用 nodes。
            // 校验放在 starter 的共享配置模型中，确保内置 socket 执行器和
            // Jedis / Lettuce / Redisson 适配器看到同一套拓扑边界，避免某个
            // 适配器宽容启动、第一次补段时才失败。
            if (topology == RedisTopology.SINGLE) {
                if (host == null || host.trim().isEmpty()) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.host must not be empty");
                }
                if (port <= 0 || port > 65535) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.port is out of range");
                }
            } else {
                if ("socket".equals(client)) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.topology cluster/sentinel requires "
                                    + "jedis/lettuce/redisson");
                }
                validateNodes();
            }

            if (topology == RedisTopology.CLUSTER) {
                if (database != 0) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.database must be 0 in cluster topology");
                }
                if (clusterMaxAttempts <= 0) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.cluster-max-attempts must be positive");
                }
            }

            if (topology == RedisTopology.SENTINEL
                    && (sentinelMaster == null || sentinelMaster.trim().isEmpty())) {
                throw new IllegalArgumentException(
                        "aegis.id.redis.sentinel-master must not be empty "
                                + "in sentinel topology");
            }
        }

        /**
         * 校验 nodes 列表。
         *
         * <p>强制 host:port 且端口为 1～65535，避免不同客户端把同一个错误
         * 配置解释成不同默认值。IPv6 场景建议使用客户端别名或公司统一代理，
         * 避免 host 中冒号语义产生歧义。</p>
         */
        private void validateNodes() {
            if (nodes == null || nodes.isEmpty()) {
                throw new IllegalArgumentException(
                        "aegis.id.redis.nodes must not be empty "
                                + "in cluster/sentinel topology");
            }
            for (String node : nodes) {
                String text = node == null ? "" : node.trim();
                int separator = text.lastIndexOf(':');
                if (separator <= 0 || separator == text.length() - 1) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.nodes must use host:port format");
                }
                String nodeHost = text.substring(0, separator).trim();
                String nodePort = text.substring(separator + 1).trim();
                int nodePortNumber;
                try {
                    nodePortNumber = Integer.parseInt(nodePort);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.nodes port must be numeric: " + text, e);
                }
                if (nodeHost.isEmpty() || nodePortNumber <= 0
                        || nodePortNumber > 65535) {
                    throw new IllegalArgumentException(
                            "aegis.id.redis.nodes entry is invalid: " + text);
                }
            }
        }

        public String getClient() {
            return client;
        }

        public void setClient(String client) {
            this.client = client;
        }

        public RedisTopology getTopology() {
            return topology;
        }

        public void setTopology(RedisTopology topology) {
            this.topology = topology;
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

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getDatabase() {
            return database;
        }

        public void setDatabase(int database) {
            this.database = database;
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

        public List<String> getNodes() {
            return nodes;
        }

        public void setNodes(List<String> nodes) {
            this.nodes = nodes == null ? new ArrayList<String>() : nodes;
        }

        public String getSentinelMaster() {
            return sentinelMaster;
        }

        public void setSentinelMaster(String sentinelMaster) {
            this.sentinelMaster = sentinelMaster;
        }

        public String getSentinelPassword() {
            return sentinelPassword;
        }

        public void setSentinelPassword(String sentinelPassword) {
            this.sentinelPassword = sentinelPassword;
        }

        public int getClusterMaxAttempts() {
            return clusterMaxAttempts;
        }

        public void setClusterMaxAttempts(int clusterMaxAttempts) {
            this.clusterMaxAttempts = clusterMaxAttempts;
        }

        public Pool getPool() {
            return pool;
        }

        public void setPool(Pool pool) {
            this.pool = pool == null ? new Pool() : pool;
        }
    }

    /**
     * Redis 连接池配置。
     *
     * <p>该配置只影响自动创建的客户端：Jedis 使用全部字段；Redisson 使用
     * maxTotal 和 minIdle；Lettuce 默认使用共享单连接，不消费本节配置。
     * 宿主应用如果自行提供连接池或客户端 Bean，应以宿主配置为准。</p>
     */
    public static class Pool {
        /** 连接池最大对象数，包含活跃与空闲连接。 */
        private int maxTotal = 64;

        /** 连接池最大空闲对象数。超过该数量的空闲连接会被回收。 */
        private int maxIdle = 16;

        /** 连接池最小空闲对象数，用于减少突发补段时的建连开销。 */
        private int minIdle = 1;

        /**
         * 校验连接池边界。
         */
        public void validate() {
            if (maxTotal <= 0 || maxIdle < 0 || minIdle < 0
                    || minIdle > maxTotal || maxIdle > maxTotal) {
                throw new IllegalArgumentException(
                        "aegis.id.pool bounds are invalid");
            }
        }

        public int getMaxTotal() {
            return maxTotal;
        }

        public void setMaxTotal(int maxTotal) {
            this.maxTotal = maxTotal;
        }

        public int getMaxIdle() {
            return maxIdle;
        }

        public void setMaxIdle(int maxIdle) {
            this.maxIdle = maxIdle;
        }

        public int getMinIdle() {
            return minIdle;
        }

        public void setMinIdle(int minIdle) {
            this.minIdle = minIdle;
        }
    }

    /**
     * Actuator 健康检查配置。
     */
    public static class Health {
        /** 是否启用 Aegis ID 健康指示器；仅在 classpath 存在 Actuator 时生效。 */
        private boolean enabled = true;

        /**
         * 只读探测的场景 ID。
         *
         * <p>为空表示不执行 DB / Redis 探测。生产 readiness 建议配置真实场景。</p>
         */
        private String sceneId;

        /**
         * 只读探测的槽 ID；必须与 sceneId 同时配置。
         *
         * <p>范围 0～255，由 V1_SLOT8_SEQ55 布局决定。</p>
         */
        private Integer slotId;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getSceneId() {
            return sceneId;
        }

        public void setSceneId(String sceneId) {
            this.sceneId = sceneId;
        }

        public Integer getSlotId() {
            return slotId;
        }

        public void setSlotId(Integer slotId) {
            this.slotId = slotId;
        }

        boolean hasTarget() {
            return sceneId != null && !sceneId.trim().isEmpty() && slotId != null;
        }

        void validate() {
            if (sceneId != null && sceneId.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "aegis.id.health.scene-id must not be blank");
            }
            if (slotId != null && (slotId < 0 || slotId > 255)) {
                throw new IllegalArgumentException(
                        "aegis.id.health.slot-id must be between 0 and 255");
            }
            if ((sceneId == null || sceneId.trim().isEmpty()) != (slotId == null)) {
                throw new IllegalArgumentException(
                        "aegis.id.health.scene-id and slot-id must be configured together");
            }
        }
    }

    /**
     * 定时对账配置。
     */
    public static class Reconciliation {
        /**
         * 是否开启定时对账。
         *
         * <p>开启前必须显式配置 targets，避免对全量未知场景做无边界扫描。</p>
         */
        private boolean enabled;

        /** 首次执行延迟，单位毫秒；给应用启动和依赖初始化留出时间。 */
        private long initialDelayMillis = 30000L;

        /** 固定延迟执行间隔，单位毫秒；上一次结束后再等待该时间。 */
        private long periodMillis = 60000L;

        /**
         * 对账执行记录容量。
         *
         * <p>仅影响默认内存实现。到达容量后删除最老记录。生产若需要长期
         * 审计，应提供数据库或审计平台版 ReconciliationReportStore。</p>
         */
        private int reportCapacity = 1000;

        /** 显式对账目标；当前版本不自动扫描全部场景。 */
        private List<Target> targets = new ArrayList<Target>();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getInitialDelayMillis() {
            return initialDelayMillis;
        }

        public void setInitialDelayMillis(long initialDelayMillis) {
            this.initialDelayMillis = initialDelayMillis;
        }

        public long getPeriodMillis() {
            return periodMillis;
        }

        public void setPeriodMillis(long periodMillis) {
            this.periodMillis = periodMillis;
        }

        public int getReportCapacity() {
            return reportCapacity;
        }

        public void setReportCapacity(int reportCapacity) {
            this.reportCapacity = reportCapacity;
        }

        public List<Target> getTargets() {
            return targets;
        }

        public void setTargets(List<Target> targets) {
            this.targets = targets == null
                    ? new ArrayList<Target>() : new ArrayList<Target>(targets);
        }

        void validate() {
            if (initialDelayMillis < 0) {
                throw new IllegalArgumentException(
                        "aegis.id.reconciliation.initial-delay-millis must not be negative");
            }
            if (periodMillis <= 0) {
                throw new IllegalArgumentException(
                        "aegis.id.reconciliation.period-millis must be positive");
            }
            if (reportCapacity <= 0) {
                throw new IllegalArgumentException(
                        "aegis.id.reconciliation.report-capacity must be positive");
            }
            if (enabled && targets.isEmpty()) {
                throw new IllegalArgumentException(
                        "aegis.id.reconciliation.targets must not be empty when reconciliation is enabled");
            }
            for (Target target : targets) {
                target.validate();
            }
        }
    }

    /** 单个 scene + slot 对账目标。 */
    public static class Target {
        /** 场景 ID。 */
        private String sceneId;

        /** 槽 ID；V1 布局有效范围 0～255。 */
        private int slotId;

        public String getSceneId() {
            return sceneId;
        }

        public void setSceneId(String sceneId) {
            this.sceneId = sceneId;
        }

        public int getSlotId() {
            return slotId;
        }

        public void setSlotId(int slotId) {
            this.slotId = slotId;
        }

        void validate() {
            if (sceneId == null || sceneId.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "aegis.id.reconciliation.targets.scene-id must not be blank");
            }
            if (slotId < 0 || slotId > 255) {
                throw new IllegalArgumentException(
                        "aegis.id.reconciliation.targets.slot-id must be between 0 and 255");
            }
        }
    }
}
