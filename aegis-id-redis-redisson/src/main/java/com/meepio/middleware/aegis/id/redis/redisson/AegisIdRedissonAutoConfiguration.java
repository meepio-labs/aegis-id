package com.meepio.middleware.aegis.id.redis.redisson;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.api.RScript;
import org.redisson.config.BaseConfig;
import org.redisson.config.BaseMasterSlaveServersConfig;
import org.redisson.config.ClusterServersConfig;
import org.redisson.config.Config;
import org.redisson.config.ReadMode;
import org.redisson.config.SentinelServersConfig;
import org.redisson.config.SingleServerConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 适配器自动装配。
 *
 * <p>启用条件：classpath 存在 Redisson、后端为 MYBATIS_REDIS，且
 * {@code aegis.id.redis.client=redisson}。装配顺序放在主自动配置之前，
 * 确保主配置创建 SegmentAllocator 前已经存在执行器。</p>
 *
 * <p>拓扑选择：SINGLE 使用 SingleServerConfig；CLUSTER 使用
 * ClusterServersConfig；SENTINEL 使用 SentinelServersConfig。Cluster 和
 * Sentinel 均显式 ReadMode.MASTER，避免 Lua 写脚本路由到只读副本。</p>
 */
@Configuration
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass(Redisson.class)
@ConditionalOnProperty(prefix = "aegis.id", name = "backend",
        havingValue = "MYBATIS_REDIS")
public class AegisIdRedissonAutoConfiguration {

    /**
     * 单机拓扑配置。
     *
     * <p>Spring 的 ConditionalOnProperty 不支持在一个 Bean 上叠加两个不同
     * 取值条件。这里用嵌套配置拆分：外层判断 client，内层判断 topology。
     * 嵌套类可以参与普通自动配置类的条件解析，并保持外层类上 Redisson
     * 和 backend 的公共启用条件不变。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "redisson")
    static class SingleTopologyConfiguration {

    /**
     * 创建默认 Redisson 单机客户端。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 校验 Redis 配置
     * 2. useSingleServer 配置地址、database、超时和连接池
     * 3. 可选设置数据密码
     * 4. Redisson.create(config)
     * 5. 容器关闭时 shutdown
     * </pre>
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
            havingValue = "single", matchIfMissing = true)
    @ConditionalOnMissingBean({RedissonClient.class, RScript.class,
            RedisScriptExecutor.class})
    public RedissonClient aegisIdRedissonSingleClient(
            AegisIdProperties properties) {
        AegisIdProperties.Redis redis = properties.getRedis();
        redis.validate();

        Config config = new Config();
        SingleServerConfig single = config.useSingleServer()
                .setAddress(redisAddress(
                        redis.getHost() + ":" + redis.getPort()))
                .setDatabase(redis.getDatabase())
                .setConnectTimeout(redis.getConnectTimeoutMillis())
                .setTimeout(redis.getReadTimeoutMillis())
                .setConnectionPoolSize(redis.getPool().getMaxTotal())
                .setConnectionMinimumIdleSize(redis.getPool().getMinIdle());
        applyPassword(single, redis);
        return Redisson.create(config);
    }
    }

    /**
     * Cluster 拓扑配置。
     *
     * <p>Cluster 不能选择非 0 database；配置校验在客户端创建前执行，
     * 避免把错误拓扑带入 Redisson 内部的 slot 重试逻辑。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "redisson")
    static class ClusterTopologyConfiguration {

    /**
     * 创建默认 Redisson Cluster 客户端。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 校验 nodes、cluster-max-attempts，并强制 database=0
     * 2. useClusterServers 添加所有种子节点
     * 3. 配置 Master 读模式、超时、密码和连接池
     * 4. Redisson.create(config)
     * </pre>
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
            havingValue = "cluster")
    @ConditionalOnMissingBean({RedissonClient.class, RScript.class,
            RedisScriptExecutor.class})
    public RedissonClient aegisIdRedissonClusterClient(
            AegisIdProperties properties) {
        AegisIdProperties.Redis redis = properties.getRedis();
        redis.validate();

        Config config = new Config();
        ClusterServersConfig cluster = config.useClusterServers()
                .setReadMode(ReadMode.MASTER);
        for (String node : redis.getNodes()) {
            cluster.addNodeAddress(redisAddress(node));
        }
        applyCommon(cluster, redis);
        applyMasterSlavePool(cluster, redis);
        return Redisson.create(config);
    }
    }

    /**
     * Sentinel 拓扑配置。
     *
     * <p>Sentinel 的 nodes 是哨兵进程地址，master 由 sentinel-master 指定。
     * 数据节点密码和哨兵密码彼此独立，允许企业内部常见的安全配置。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "redisson")
    static class SentinelTopologyConfiguration {

    /**
     * 创建默认 Redisson Sentinel 客户端。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 校验 nodes、sentinel-master、数据密码和超时
     * 2. useSentinelServers 添加哨兵节点并指定 master
     * 3. 配置 Master 读模式、database、超时、密码和连接池
     * 4. Redisson.create(config)
     * </pre>
     */
    @Bean(destroyMethod = "shutdown")
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
            havingValue = "sentinel")
    @ConditionalOnMissingBean({RedissonClient.class, RScript.class,
            RedisScriptExecutor.class})
    public RedissonClient aegisIdRedissonSentinelClient(
            AegisIdProperties properties) {
        AegisIdProperties.Redis redis = properties.getRedis();
        redis.validate();

        Config config = new Config();
        SentinelServersConfig sentinel = config.useSentinelServers()
                .setMasterName(redis.getSentinelMaster())
                .setReadMode(ReadMode.MASTER)
                .setDatabase(redis.getDatabase());
        for (String node : redis.getNodes()) {
            sentinel.addSentinelAddress(redisAddress(node));
        }
        if (hasText(redis.getSentinelPassword())) {
            sentinel.setSentinelPassword(redis.getSentinelPassword());
        }
        applyCommon(sentinel, redis);
        applyMasterSlavePool(sentinel, redis);
        return Redisson.create(config);
    }
    }

    /**
     * 包装 Redisson RScript。
     *
     * <p>优先复用宿主 RScript；否则从 RedissonClient 获取。自定义
     * RedisScriptExecutor Bean 优先生效。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "redisson")
    @ConditionalOnMissingBean(RedisScriptExecutor.class)
    public RedisScriptExecutor redisScriptExecutor(
            ObjectProvider<RScript> scriptProvider,
            ObjectProvider<RedissonClient> clientProvider) {
        RScript script = scriptProvider.getIfAvailable();
        if (script == null) {
            script = clientProvider.getObject().getScript();
        }
        return new RedissonRedisScriptExecutor(script);
    }

    /**
     * 把 host:port 转换为 Redisson redis:// 地址。
     */
    private static String redisAddress(String hostPort) {
        return "redis://" + hostPort.trim();
    }

    /**
     * 设置三种拓扑共用的超时和数据密码。
     */
    private static void applyCommon(BaseConfig<?> config,
            AegisIdProperties.Redis redis) {
        config.setConnectTimeout(redis.getConnectTimeoutMillis());
        config.setTimeout(redis.getReadTimeoutMillis());
        applyPassword(config, redis);
    }

    /**
     * 设置数据节点密码。
     */
    private static void applyPassword(BaseConfig<?> config,
            AegisIdProperties.Redis redis) {
        if (hasText(redis.getPassword())) {
            config.setPassword(redis.getPassword());
        }
    }

    /**
     * 设置 Cluster / Sentinel 主连接池。
     *
     * <p>ReadMode.MASTER 下发号脚本不会读从库；仍同步设置从库池参数，
     * 避免 Redisson 后续拓扑探测或复制命令使用过小默认池。</p>
     */
    private static void applyMasterSlavePool(
            BaseMasterSlaveServersConfig<?> config,
            AegisIdProperties.Redis redis) {
        config.setMasterConnectionPoolSize(redis.getPool().getMaxTotal());
        config.setMasterConnectionMinimumIdleSize(redis.getPool().getMinIdle());
        config.setSlaveConnectionPoolSize(redis.getPool().getMaxTotal());
        config.setSlaveConnectionMinimumIdleSize(redis.getPool().getMinIdle());
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
