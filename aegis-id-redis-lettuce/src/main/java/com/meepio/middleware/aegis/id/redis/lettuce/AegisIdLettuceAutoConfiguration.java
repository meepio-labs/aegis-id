package com.meepio.middleware.aegis.id.redis.lettuce;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.api.sync.RedisScriptingCommands;
import io.lettuce.core.cluster.RedisClusterClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Lettuce 适配器自动装配。
 *
 * <p>启用条件：classpath 存在 Lettuce、后端为 MYBATIS_REDIS，且
 * {@code aegis.id.redis.client=lettuce}。装配顺序放在主自动配置之前，
 * 确保主配置创建 SegmentAllocator 前已经存在执行器。</p>
 *
 * <p>拓扑选择：SINGLE / SENTINEL 使用 RedisClient；CLUSTER 使用
 * RedisClusterClient。执行器统一依赖 RedisScriptingCommands，不感知具体
 * 连接形态。</p>
 */
@Configuration
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass(RedisClient.class)
@ConditionalOnProperty(prefix = "aegis.id", name = "backend",
        havingValue = "MYBATIS_REDIS")
public class AegisIdLettuceAutoConfiguration {

    /**
     * 单机拓扑配置。
     *
     * <p>Spring 的 ConditionalOnProperty 不支持在一个 Bean 上叠加两个不同
     * 取值条件。这里用嵌套配置拆分：外层判断 client，内层判断 topology。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    static class SingleTopologyConfiguration {

        /**
         * 创建 Lettuce 单机客户端。
         *
         * <p>执行流程：</p>
         * <pre>
         * 1. 校验 Redis 配置
         * 2. 构造 RedisURI：host、port、database、read timeout、password
         * 3. RedisClient.create(uri)
         * 4. 容器关闭时 shutdown，释放 Netty 资源
         * </pre>
         */
        @Bean(destroyMethod = "shutdown")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "single", matchIfMissing = true)
        @ConditionalOnMissingBean({RedisClient.class, RedisClusterClient.class,
                StatefulRedisConnection.class, RedisCommands.class,
                RedisScriptingCommands.class, RedisScriptExecutor.class})
        public RedisClient aegisIdLettuceSingleClient(
                AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();
            return RedisClient.create(singleUri(redis));
        }

        /**
         * 创建默认单机同步连接。
         */
        @Bean(destroyMethod = "close")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "single", matchIfMissing = true)
        @ConditionalOnMissingBean({StatefulRedisConnection.class,
                RedisCommands.class, RedisScriptingCommands.class,
                RedisScriptExecutor.class})
        public StatefulRedisConnection<String, String> aegisIdLettuceSingleConnection(
                ObjectProvider<RedisClient> clientProvider) {
            return clientProvider.getObject().connect();
        }
    }

    /**
     * Sentinel 拓扑配置。
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    static class SentinelTopologyConfiguration {

        /**
         * 创建 Lettuce Sentinel 客户端。
         *
         * <p>执行流程：</p>
         * <pre>
         * 1. 校验 nodes、sentinel-master、数据密码和超时
         * 2. 第一个 node 初始化 Sentinel URI，并写入 master 名称
         * 3. 其余 node 通过 withSentinel 追加
         * 4. 设置数据节点 database / password / read timeout
         * </pre>
         */
        @Bean(destroyMethod = "shutdown")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "sentinel")
        @ConditionalOnMissingBean({RedisClient.class, RedisClusterClient.class,
                StatefulRedisConnection.class, RedisCommands.class,
                RedisScriptingCommands.class, RedisScriptExecutor.class})
        public RedisClient aegisIdLettuceSentinelClient(
                AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();
            return RedisClient.create(sentinelUri(redis));
        }

        /**
         * 创建默认 Sentinel 同步连接。
         */
        @Bean(destroyMethod = "close")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "sentinel")
        @ConditionalOnMissingBean({StatefulRedisConnection.class,
                RedisCommands.class, RedisScriptingCommands.class,
                RedisScriptExecutor.class})
        public StatefulRedisConnection<String, String> aegisIdLettuceSentinelConnection(
                ObjectProvider<RedisClient> clientProvider) {
            return clientProvider.getObject().connect();
        }
    }

    /**
     * Cluster 拓扑配置。
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    static class ClusterTopologyConfiguration {

        /**
         * 创建 Lettuce Cluster 客户端。
         *
         * <p>执行流程：</p>
         * <pre>
         * 1. 校验 nodes、cluster-max-attempts，并强制 database=0
         * 2. 每个 node 构造一个种子 RedisURI
         * 3. RedisClusterClient.create(uris)
         * 4. 连接后由 Lettuce 自动发现完整拓扑并按 slot 路由
         * </pre>
         */
        @Bean(destroyMethod = "shutdown")
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "topology",
                havingValue = "cluster")
        @ConditionalOnMissingBean({RedisClient.class, RedisClusterClient.class,
                StatefulRedisConnection.class, RedisCommands.class,
                RedisScriptingCommands.class, RedisScriptExecutor.class})
        public RedisClusterClient aegisIdLettuceClusterClient(
                AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();
            return RedisClusterClient.create(clusterUris(redis));
        }
    }

    /**
     * 包装 Lettuce 脚本命令对象。
     *
     * <p>选择顺序：宿主 RedisScriptingCommands / RedisCommands 优先；其次
     * Cluster 客户端；最后使用单机或 Sentinel 连接。自定义
     * RedisScriptExecutor Bean 优先生效。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
            havingValue = "lettuce")
    @ConditionalOnMissingBean(RedisScriptExecutor.class)
    public RedisScriptExecutor redisScriptExecutor(
            ObjectProvider<RedisScriptingCommands<String, String>> scriptingProvider,
            ObjectProvider<RedisCommands<String, String>> commandsProvider,
            ObjectProvider<StatefulRedisConnection<String, String>> connectionProvider,
            ObjectProvider<RedisClusterClient> clusterClientProvider,
            ObjectProvider<RedisClient> clientProvider) {
        RedisScriptingCommands<String, String> commands =
                scriptingProvider.getIfAvailable();
        if (commands == null) {
            commands = commandsProvider.getIfAvailable();
        }
        if (commands != null) {
            return new LettuceRedisScriptExecutor(commands);
        }

        RedisClusterClient clusterClient = clusterClientProvider.getIfAvailable();
        if (clusterClient != null) {
            return new LettuceRedisScriptExecutor(clusterClient.connect().sync());
        }

        StatefulRedisConnection<String, String> connection =
                connectionProvider.getIfAvailable();
        if (connection != null) {
            return new LettuceRedisScriptExecutor(connection.sync());
        }

        RedisClient client = clientProvider.getIfAvailable();
        if (client != null) {
            return new LettuceRedisScriptExecutor(client.connect().sync());
        }

        throw new IllegalStateException(
                "lettuce adapter requires a RedisClient or RedisClusterClient bean");
    }

    /**
     * 构造单机 URI。
     */
    private static RedisURI singleUri(AegisIdProperties.Redis redis) {
        RedisURI.Builder builder = RedisURI.Builder
                .redis(redis.getHost(), redis.getPort())
                .withDatabase(redis.getDatabase())
                .withTimeout(Duration.ofMillis(redis.getReadTimeoutMillis()));
        applyDataPassword(builder, redis);
        return builder.build();
    }

    /**
     * 构造 Sentinel URI。
     */
    private static RedisURI sentinelUri(AegisIdProperties.Redis redis) {
        HostPort first = hostPort(redis.getNodes().get(0));
        RedisURI.Builder builder;
        if (hasText(redis.getSentinelPassword())) {
            builder = RedisURI.Builder.sentinel(first.host, first.port,
                    redis.getSentinelMaster(), redis.getSentinelPassword());
        } else {
            builder = RedisURI.Builder.sentinel(first.host, first.port,
                    redis.getSentinelMaster());
        }

        for (int i = 1; i < redis.getNodes().size(); i++) {
            HostPort node = hostPort(redis.getNodes().get(i));
            if (hasText(redis.getSentinelPassword())) {
                builder.withSentinel(node.host, node.port,
                        redis.getSentinelPassword());
            } else {
                builder.withSentinel(node.host, node.port);
            }
        }

        builder.withDatabase(redis.getDatabase())
                .withTimeout(Duration.ofMillis(redis.getReadTimeoutMillis()));
        applyDataPassword(builder, redis);
        return builder.build();
    }

    /**
     * 构造 Cluster 种子 URI 列表。
     */
    private static List<RedisURI> clusterUris(AegisIdProperties.Redis redis) {
        List<RedisURI> uris = new ArrayList<RedisURI>();
        for (String node : redis.getNodes()) {
            HostPort hostPort = hostPort(node);
            RedisURI.Builder builder = RedisURI.Builder
                    .redis(hostPort.host, hostPort.port)
                    .withTimeout(Duration.ofMillis(redis.getReadTimeoutMillis()));
            applyDataPassword(builder, redis);
            uris.add(builder.build());
        }
        return uris;
    }

    private static void applyDataPassword(RedisURI.Builder builder,
            AegisIdProperties.Redis redis) {
        if (hasText(redis.getPassword())) {
            builder.withPassword(redis.getPassword());
        }
    }

    private static HostPort hostPort(String node) {
        String text = node.trim();
        int separator = text.lastIndexOf(':');
        return new HostPort(text.substring(0, separator).trim(),
                Integer.parseInt(text.substring(separator + 1).trim()));
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    /**
     * 内部 host:port 解析结果。
     */
    private static final class HostPort {
        private final String host;
        private final int port;

        private HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }
}
