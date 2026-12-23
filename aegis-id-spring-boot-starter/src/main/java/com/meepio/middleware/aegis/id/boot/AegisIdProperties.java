package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.config.AegisIdBackend;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;

import java.nio.file.Path;
import java.nio.file.Paths;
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
    }
}
