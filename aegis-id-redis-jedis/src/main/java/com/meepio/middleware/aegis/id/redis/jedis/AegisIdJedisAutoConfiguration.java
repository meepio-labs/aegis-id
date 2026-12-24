package com.meepio.middleware.aegis.id.redis.jedis;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.JedisCluster;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisSentinelPool;
import redis.clients.jedis.UnifiedJedis;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * Jedis 适配器自动装配。
 *
 * <p>启用条件：classpath 存在 Jedis、后端为 MYBATIS_REDIS，且
 * {@code aegis.id.redis.client=jedis}。装配顺序放在主自动配置之前，
 * 确保主配置创建 SegmentAllocator 前已经存在执行器。</p>
 *
 * <p>拓扑选择：</p>
 * <ul>
 *   <li>SINGLE：JedisPool；</li>
 *   <li>SENTINEL：JedisSentinelPool；</li>
 *   <li>CLUSTER：JedisCluster。</li>
 * </ul>
 */
@Configuration
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass(JedisPool.class)
@ConditionalOnProperty(prefix = "aegis.id", name = "backend",
        havingValue = "MYBATIS_REDIS")
public class AegisIdJedisAutoConfiguration {

    /**
     * 单机拓扑配置。
     *
     * <p>Spring 的 ConditionalOnProperty 不支持在一个 Bean 上叠加两个不同
     * 取值条件。这里用嵌套配置拆分：外层判断 client，内层判断 topology。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "jedis")
    static class SingleTopologyConfiguration {

        /**
         * 创建默认 Jedis 单机连接池。
         *
         * <p>执行流程：</p>
         * <pre>
         * 1. 校验 host / port / database / timeout / pool 边界
         * 2. 配置 commons-pool 的 maxTotal / maxIdle / minIdle
         * 3. 配置 Jedis 的连接超时、读超时、密码和 database
         * 4. 返回 JedisPool，容器关闭时自动 close
         * </pre>
         *
         * <p>宿主已提供 JedisPool、JedisSentinelPool、JedisCluster、
         * UnifiedJedis 或 RedisScriptExecutor 时，本 Bean 不创建。</p>
         */
        @Bean(destroyMethod = "close")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "single", matchIfMissing = true)
        @ConditionalOnMissingBean({JedisPool.class, JedisSentinelPool.class,
                JedisCluster.class, UnifiedJedis.class, RedisScriptExecutor.class})
        public JedisPool aegisIdJedisPool(AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();
            return new JedisPool(jedisPoolConfig(redis),
                    new HostAndPort(redis.getHost(), redis.getPort()),
                    dataClientConfig(redis));
        }
    }

    /**
     * Sentinel 拓扑配置。
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "jedis")
    static class SentinelTopologyConfiguration {

        /**
         * 创建默认 Jedis Sentinel 连接池。
         *
         * <p>执行流程：</p>
         * <pre>
         * 1. 校验 nodes、sentinel-master、数据密码和超时
         * 2. nodes 解析为哨兵 HostAndPort 集合
         * 3. 分别构造数据节点配置和哨兵节点配置
         * 4. JedisSentinelPool 从哨兵解析当前 master，并维护 Jedis 连接池
         * </pre>
         *
         * <p>{@code password} 只用于数据节点；哨兵进程启用独立 ACL 时配置
         * {@code sentinel-password}。</p>
         */
        @Bean(destroyMethod = "close")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "sentinel")
        @ConditionalOnMissingBean({JedisPool.class, JedisSentinelPool.class,
                JedisCluster.class, UnifiedJedis.class, RedisScriptExecutor.class})
        public JedisSentinelPool aegisIdJedisSentinelPool(
                AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();
            return new JedisSentinelPool(
                    redis.getSentinelMaster(),
                    hostAndPorts(redis),
                    jedisPoolConfig(redis),
                    dataClientConfig(redis),
                    sentinelClientConfig(redis));
        }
    }

    /**
     * Cluster 拓扑配置。
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "jedis")
    static class ClusterTopologyConfiguration {

        /**
         * 创建默认 JedisCluster 客户端。
         *
         * <p>执行流程：</p>
         * <pre>
         * 1. 校验 nodes、cluster-max-attempts，并强制 database=0
         * 2. nodes 解析为种子 HostAndPort 集合
         * 3. 配置连接池、连接超时、读超时和数据密码
         * 4. JedisCluster 自动发现完整拓扑并按 slot 路由命令
         * </pre>
         *
         * <p>Aegis ID 的 stateKey / allocKey 共用槽级 hash tag，因此 Lua 涉及
         * 的 key 会落在同一 Cluster slot，客户端不需要本地聚合或二次路由。</p>
         */
        @Bean(destroyMethod = "close")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "cluster")
        @ConditionalOnMissingBean({JedisPool.class, JedisSentinelPool.class,
                JedisCluster.class, UnifiedJedis.class, RedisScriptExecutor.class})
        public JedisCluster aegisIdJedisCluster(AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();

            GenericObjectPoolConfig<Connection> connectionPoolConfig =
                    new GenericObjectPoolConfig<Connection>();
            connectionPoolConfig.setMaxTotal(redis.getPool().getMaxTotal());
            connectionPoolConfig.setMaxIdle(redis.getPool().getMaxIdle());
            connectionPoolConfig.setMinIdle(redis.getPool().getMinIdle());

            return new JedisCluster(
                    hostAndPorts(redis),
                    dataClientConfig(redis),
                    redis.getClusterMaxAttempts(),
                    Duration.ofMillis(redis.getReadTimeoutMillis()),
                    connectionPoolConfig);
        }
    }

    /**
     * 把 Jedis 资源包装为 Aegis ID 脚本执行器。
     *
     * <p>选择顺序：宿主 JedisPool / JedisSentinelPool 优先，其次 JedisCluster
     * 或其他 UnifiedJedis。宿主应用如果自定义 RedisScriptExecutor，本 Bean
     * 不创建，也不会自动建连。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "jedis")
    @ConditionalOnMissingBean(RedisScriptExecutor.class)
    public RedisScriptExecutor redisScriptExecutor(
            ObjectProvider<JedisPool> jedisPoolProvider,
            ObjectProvider<JedisSentinelPool> sentinelPoolProvider,
            ObjectProvider<JedisCluster> clusterProvider,
            ObjectProvider<UnifiedJedis> unifiedJedisProvider) {
        JedisPool jedisPool = jedisPoolProvider.getIfAvailable();
        if (jedisPool != null) {
            return new JedisRedisScriptExecutor(jedisPool);
        }

        JedisSentinelPool sentinelPool = sentinelPoolProvider.getIfAvailable();
        if (sentinelPool != null) {
            return new JedisRedisScriptExecutor(sentinelPool);
        }

        JedisCluster cluster = clusterProvider.getIfAvailable();
        if (cluster != null) {
            return new JedisRedisScriptExecutor(cluster);
        }

        UnifiedJedis unifiedJedis = unifiedJedisProvider.getIfAvailable();
        if (unifiedJedis != null) {
            return new JedisRedisScriptExecutor(unifiedJedis);
        }

        throw new IllegalStateException(
                "jedis adapter requires a JedisPool, JedisSentinelPool or "
                        + "JedisCluster bean");
    }

    /**
     * 构造 Jedis 单机 / Sentinel 连接池配置。
     */
    private static GenericObjectPoolConfig<Jedis> jedisPoolConfig(
            AegisIdProperties.Redis redis) {
        GenericObjectPoolConfig<Jedis> poolConfig =
                new GenericObjectPoolConfig<Jedis>();
        poolConfig.setMaxTotal(redis.getPool().getMaxTotal());
        poolConfig.setMaxIdle(redis.getPool().getMaxIdle());
        poolConfig.setMinIdle(redis.getPool().getMinIdle());
        return poolConfig;
    }

    /**
     * 构造 Redis 数据节点客户端配置。
     */
    private static JedisClientConfig dataClientConfig(
            AegisIdProperties.Redis redis) {
        DefaultJedisClientConfig.Builder builder = DefaultJedisClientConfig
                .builder()
                .connectionTimeoutMillis(redis.getConnectTimeoutMillis())
                .socketTimeoutMillis(redis.getReadTimeoutMillis())
                .database(redis.getDatabase());
        if (redis.getPassword() != null
                && !redis.getPassword().trim().isEmpty()) {
            builder.password(redis.getPassword());
        }
        return builder.build();
    }

    /**
     * 构造 Sentinel 节点客户端配置。
     *
     * <p>哨兵节点通常不执行 SELECT；这里固定 database=0，确保 Jedis 不会
     * 对哨兵发送非 0 库选择命令。</p>
     */
    private static JedisClientConfig sentinelClientConfig(
            AegisIdProperties.Redis redis) {
        DefaultJedisClientConfig.Builder builder = DefaultJedisClientConfig
                .builder()
                .connectionTimeoutMillis(redis.getConnectTimeoutMillis())
                .socketTimeoutMillis(redis.getReadTimeoutMillis())
                .database(0);
        if (redis.getSentinelPassword() != null
                && !redis.getSentinelPassword().trim().isEmpty()) {
            builder.password(redis.getSentinelPassword());
        }
        return builder.build();
    }

    /**
     * 解析 Cluster / Sentinel nodes。
     */
    private static Set<HostAndPort> hostAndPorts(AegisIdProperties.Redis redis) {
        Set<HostAndPort> nodes = new HashSet<HostAndPort>();
        for (String node : redis.getNodes()) {
            String text = node.trim();
            int separator = text.lastIndexOf(':');
            nodes.add(new HostAndPort(
                    text.substring(0, separator).trim(),
                    Integer.parseInt(text.substring(separator + 1).trim())));
        }
        return nodes;
    }
}
