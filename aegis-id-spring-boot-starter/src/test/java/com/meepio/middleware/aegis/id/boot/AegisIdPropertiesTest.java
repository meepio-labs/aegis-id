package com.meepio.middleware.aegis.id.boot;

import org.junit.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * Redis 拓扑配置校验测试。
 *
 * <p>这些测试不建立 Redis 连接，目标是把非法拓扑配置挡在客户端创建之前，
 * 确保 Jedis / Lettuce / Redisson 三个适配器共享同一套输入边界。</p>
 */
public class AegisIdPropertiesTest {

    /**
     * 默认 SINGLE + socket 配置应保持历史兼容。
     */
    @Test
    public void shouldAcceptDefaultSingleTopology() {
        AegisIdProperties.Redis redis = new AegisIdProperties.Redis();
        redis.validate();
        assertEquals(AegisIdProperties.Redis.RedisTopology.SINGLE,
                redis.getTopology());
    }

    /**
     * Cluster 必须提供 nodes，且 database 只能为 0。
     */
    @Test
    public void shouldRejectClusterWithoutNodes() {
        AegisIdProperties.Redis redis = redis("jedis",
                AegisIdProperties.Redis.RedisTopology.CLUSTER);
        assertInvalid(redis, "aegis.id.redis.nodes must not be empty");
    }

    /**
     * Redis Cluster 不支持逻辑库，非 0 database 直接拒绝。
     */
    @Test
    public void shouldRejectClusterWithNonZeroDatabase() {
        AegisIdProperties.Redis redis = redis("jedis",
                AegisIdProperties.Redis.RedisTopology.CLUSTER);
        redis.setNodes(Arrays.asList("redis-1:6379"));
        redis.setDatabase(2);
        assertInvalid(redis, "aegis.id.redis.database must be 0");
    }

    /**
     * Sentinel 必须显式指定 master 名称。
     */
    @Test
    public void shouldRejectSentinelWithoutMaster() {
        AegisIdProperties.Redis redis = redis("lettuce",
                AegisIdProperties.Redis.RedisTopology.SENTINEL);
        redis.setNodes(Arrays.asList("sentinel-1:26379"));
        assertInvalid(redis, "aegis.id.redis.sentinel-master");
    }

    /**
     * nodes 必须是 host:port，不能依赖各客户端的宽容解析。
     */
    @Test
    public void shouldRejectInvalidNodeFormat() {
        AegisIdProperties.Redis redis = redis("redisson",
                AegisIdProperties.Redis.RedisTopology.CLUSTER);
        redis.setNodes(Arrays.asList("redis-1"));
        assertInvalid(redis, "aegis.id.redis.nodes must use host:port");
    }

    /**
     * 内置 socket 执行器不支持 Cluster / Sentinel。
     */
    @Test
    public void shouldRejectSocketClientWithClusterTopology() {
        AegisIdProperties.Redis redis = redis("socket",
                AegisIdProperties.Redis.RedisTopology.CLUSTER);
        redis.setNodes(Arrays.asList("redis-1:6379"));
        assertInvalid(redis, "requires jedis/lettuce/redisson");
    }

    /**
     * K8s / 环境变量通常用逗号分隔 nodes，Binder 应转换为 List。
     *
     * <p>执行流程：</p>
     * <pre>
     * 1. 构造 aegis.id.redis.nodes=host:port,host:port 的属性源
     * 2. 绑定完整 aegis.id 前缀
     * 3. 断言 nodes 按逗号拆分且顺序保持不变
     * </pre>
     *
     * <p>该测试保证 ConfigMap 中的一行环境变量可以驱动 Cluster / Sentinel
     * 自动装配，不需要业务方额外写 YAML 列表。</p>
     */
    @Test
    public void shouldBindCommaSeparatedNodesFromEnvironment() {
        Map<String, Object> source = new HashMap<String, Object>();
        source.put("aegis.id.redis.nodes",
                "redis-1:6379,redis-2:6380,redis-3:6381");
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(
                new MapPropertySource("aegisTest", source));

        AegisIdProperties properties = Binder.get(environment)
                .bind("aegis.id", Bindable.of(AegisIdProperties.class))
                .get();

        assertEquals(Arrays.asList("redis-1:6379", "redis-2:6380",
                "redis-3:6381"), properties.getRedis().getNodes());
    }

    private static AegisIdProperties.Redis redis(String client,
            AegisIdProperties.Redis.RedisTopology topology) {
        AegisIdProperties.Redis redis = new AegisIdProperties.Redis();
        redis.setClient(client);
        redis.setTopology(topology);
        return redis;
    }

    private static void assertInvalid(AegisIdProperties.Redis redis,
            String expectedMessagePart) {
        try {
            redis.validate();
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            if (!expected.getMessage().contains(expectedMessagePart)) {
                fail("unexpected message: " + expected.getMessage());
            }
        }
    }
}
