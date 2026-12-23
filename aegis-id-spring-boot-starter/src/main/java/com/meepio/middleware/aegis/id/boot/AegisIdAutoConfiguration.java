package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.config.AegisIdBackend;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.FileAllocationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.FileRangeAuthorizationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntentStore;
import com.meepio.middleware.aegis.id.core.reconcile.LoggingReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.CompositeReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationJob;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationMetrics;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationTarget;
import com.meepio.middleware.aegis.id.core.reconcile.ScheduledReconciliationService;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.core.service.LayeredAegisIdService;
import com.meepio.middleware.aegis.id.mybatis.MyBatisAegisIdAuthority;
import com.meepio.middleware.aegis.id.mybatis.MyBatisReconciliationReportStore;
import org.springframework.beans.factory.ObjectProvider;
import com.meepio.middleware.aegis.id.redis.RedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.RedisSegmentStore;
import com.meepio.middleware.aegis.id.redis.SocketRedisScriptExecutor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.SmartLifecycle;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Aegis ID Spring Boot 自动装配。
 *
 * <p>自动装配遵守平台的三层协议：</p>
 * <ol>
 *   <li>DB 是权威层：只有 {@link MyBatisAegisIdAuthority} 可以推进授权边界；</li>
 *   <li>Redis 是拆段层：只在已授权区间内给 JVM 分配小批；</li>
 *   <li>JVM 是消费层：使用请求前持久化的 alloc_id 做幂等恢复。</li>
 * </ol>
 *
 * <p>{@code MYBATIS_REDIS} 模式要求应用提供 {@link SqlSessionTemplate}
 * 和事务管理器。Aegis ID 不隐式创建 DataSource，避免数据库连接配置与应用
 * 主事务配置发生分裂。Redis 访问通过 {@link RedisScriptExecutor} 抽象注入。
 * 应用可以提供自己的执行器；未提供时，Boot 模块会按 {@code aegis.id.redis.*}
 * 配置创建内置 Socket + RESP 执行器，保证最小依赖也能启动。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AegisIdProperties.class)
public class AegisIdAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AegisIdSettings aegisIdSettings(AegisIdProperties properties) {
        return properties.toSettings();
    }

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id", name = "backend",
            havingValue = "MYBATIS_REDIS")
    @ConditionalOnBean(SqlSessionTemplate.class)
    @ConditionalOnMissingBean(AegisIdAuthority.class)
    public AegisIdAuthority aegisIdAuthority(SqlSessionTemplate sqlSessionTemplate,
            PlatformTransactionManager transactionManager) {
        return new MyBatisAegisIdAuthority(sqlSessionTemplate,
                new TransactionTemplate(transactionManager));
    }

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id", name = "backend",
            havingValue = "MYBATIS_REDIS")
    @ConditionalOnMissingBean(SegmentAllocator.class)
    public SegmentAllocator segmentAllocator(
            ObjectProvider<RedisScriptExecutor> executorProvider) {
        // 执行器通过 ObjectProvider 延迟获取，避免同一个自动装配类内部
        // Bean 定义顺序影响 @ConditionalOnBean 的判定。
        RedisScriptExecutor executor = executorProvider.getIfAvailable();
        if (executor == null) {
            throw new AegisIdException(
                    "MYBATIS_REDIS backend requires a RedisScriptExecutor bean");
        }
        return new DefaultSegmentAllocator(new RedisSegmentStore(executor));
    }

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id", name = "backend",
            havingValue = "MYBATIS_REDIS")
    @ConditionalOnMissingBean(AllocationIntentStore.class)
    public AllocationIntentStore allocationIntentStore(AegisIdProperties properties) {
        return new FileAllocationIntentStore(properties.defaultIntentDirectory());
    }

    @Bean
    @ConditionalOnProperty(prefix = "aegis.id", name = "backend",
            havingValue = "MYBATIS_REDIS")
    @ConditionalOnMissingBean(RangeAuthorizationIntentStore.class)
    public RangeAuthorizationIntentStore rangeAuthorizationIntentStore(
            AegisIdProperties properties) {
        return new FileRangeAuthorizationIntentStore(properties.defaultIntentDirectory());
    }

    @Bean
    @ConditionalOnMissingBean(AegisIdService.class)
    public AegisIdService aegisIdService(AegisIdSettings settings,
            ObjectProvider<AegisIdAuthority> authorityProvider,
            ObjectProvider<SegmentAllocator> allocatorProvider,
            ObjectProvider<AllocationIntentStore> intentStoreProvider,
            ObjectProvider<RangeAuthorizationIntentStore> rangeIntentStoreProvider) {
        if (settings.getBackend() == null
                || settings.getBackend() == AegisIdBackend.MEMORY) {
            return new InMemoryAegisIdService(settings);
        }

        AegisIdAuthority authority = authorityProvider.getIfAvailable();
        SegmentAllocator allocator = allocatorProvider.getIfAvailable();
        AllocationIntentStore intentStore = intentStoreProvider.getIfAvailable();
        RangeAuthorizationIntentStore rangeIntentStore =
                rangeIntentStoreProvider.getIfAvailable();
        if (authority == null || allocator == null || intentStore == null) {
            throw new AegisIdException("MYBATIS_REDIS backend requires AegisIdAuthority, "
                    + "SegmentAllocator and AllocationIntentStore beans");
        }
        LayeredAegisIdService service = new LayeredAegisIdService(authority, allocator,
                intentStore, settings.getAllocBatchSize(), settings.getConsumer(),
                rangeIntentStore);
        service.recoverPendingAllocations();
        return service;
    }

    /**
     * 定时对账装配。
     *
     * <p>只有 backend 提供了 AegisIdAuthority 和 SegmentAllocator，且配置
     * 显式开启并声明目标时才会生效。默认关闭，避免所有业务实例重复对账。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id.reconciliation", name = "enabled",
            havingValue = "true")
    @ConditionalOnBean({AegisIdAuthority.class, SegmentAllocator.class})
    public SegmentReconciler segmentReconciler(AegisIdAuthority authority,
            SegmentAllocator allocator) {
        return new SegmentReconciler(authority, allocator);
    }

    @Bean
    @ConditionalOnMissingBean(ReconciliationAlertListener.class)
    public ReconciliationAlertListener reconciliationAlertListener() {
        return new LoggingReconciliationAlertListener();
    }

    /**
     * MYBATIS_REDIS 模式下的 DB 持久化对账执行记录存储。
     *
     * <p>装配流程：</p>
     * <ol>
     *   <li>定时对账已开启，容器中存在 {@link SegmentReconciler}；</li>
     *   <li>分层后端使用宿主应用的 MyBatis 会话和事务管理器；</li>
     *   <li>摘要与差异明细在同一事务内写入，服务重启后仍可查询。</li>
     * </ol>
     *
     * <p>该 Bean 必须声明在内存实现之前，才能在两者条件都满足时优先选择
     * DB 版本；应用自定义 {@link ReconciliationReportStore} 时仍然优先。</p>
     */
    @Bean
    @ConditionalOnProperty(prefix = "aegis.id", name = "backend",
            havingValue = "MYBATIS_REDIS")
    @ConditionalOnBean({SegmentReconciler.class, SqlSessionTemplate.class,
            PlatformTransactionManager.class})
    @ConditionalOnMissingBean(ReconciliationReportStore.class)
    public ReconciliationReportStore mybatisReconciliationReportStore(
            SqlSessionTemplate sqlSessionTemplate,
            PlatformTransactionManager transactionManager) {
        return new MyBatisReconciliationReportStore(sqlSessionTemplate,
                new TransactionTemplate(transactionManager));
    }

    /**
     * 默认内存对账执行记录存储。
     *
     * <p>仅在定时对账开启且没有 DB 或应用自定义实现时创建，避免未使用
     * 对账的应用额外持有状态。MEMORY 后端和测试场景使用该实现。</p>
     */
    @Bean
    @ConditionalOnBean(SegmentReconciler.class)
    @ConditionalOnMissingBean(ReconciliationReportStore.class)
    public ReconciliationReportStore reconciliationReportStore(
            AegisIdProperties properties) {
        properties.getReconciliation().validate();
        return new InMemoryReconciliationReportStore(
                properties.getReconciliation().getReportCapacity());
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnBean(SegmentReconciler.class)
    public ScheduledExecutorService aegisIdReconciliationExecutor() {
        return Executors.newSingleThreadScheduledExecutor(
                new AegisIdReconciliationThreadFactory());
    }

    @Bean
    @ConditionalOnBean(SegmentReconciler.class)
    public ScheduledReconciliationService scheduledReconciliationService(
            SegmentReconciler reconciler,
            ObjectProvider<ReconciliationAlertListener> listenersProvider,
            AegisIdProperties properties,
            ObjectProvider<ReconciliationReportStore> reportStoreProvider,
            ObjectProvider<ReconciliationMetrics> metricsProvider,
            @Qualifier("aegisIdReconciliationExecutor")
            ScheduledExecutorService executor) {
        AegisIdProperties.Reconciliation configuration = properties.getReconciliation();
        configuration.validate();

        // Spring 容器中可能同时存在多个监听器：默认日志监听器、公司告警适配器、
        // Micrometer 桥接和管理模块的 CRITICAL 自动冻结监听器。这里统一收集为
        // Composite，保证每个监听器都能收到同一份报告，且单个监听器异常不会
        // 阻断其他监听器。
        List<ReconciliationAlertListener> listeners = new ArrayList<ReconciliationAlertListener>();
        for (ReconciliationAlertListener listener : listenersProvider.orderedStream()
                .collect(Collectors.<ReconciliationAlertListener>toList())) {
            listeners.add(listener);
        }

        List<ReconciliationTarget> targets = new ArrayList<ReconciliationTarget>();
        for (AegisIdProperties.Target target : configuration.getTargets()) {
            targets.add(ReconciliationTarget.of(target.getSceneId(), target.getSlotId()));
        }
        ReconciliationJob job = new ReconciliationJob(reconciler,
                new CompositeReconciliationAlertListener(listeners), targets,
                reportStoreProvider.getIfAvailable(),
                metricsProvider.getIfAvailable());
        return new ScheduledReconciliationService(job, executor,
                configuration.getInitialDelayMillis(), configuration.getPeriodMillis());
    }

    @Bean
    @ConditionalOnBean(ScheduledReconciliationService.class)
    public SmartLifecycle aegisIdReconciliationLifecycle(
            ScheduledReconciliationService service) {
        return new AegisIdReconciliationLifecycle(service);
    }

    /**
     * 内置 Socket Redis 执行器配置。
     *
     * <p>Spring 的 {@code @ConditionalOnProperty} 不支持在同一元素上叠加
     * 多个不同取值条件。这里把 backend 条件放在嵌套配置类，把 client
     * 条件放在 Bean 方法上，两者按 AND 语义共同生效。</p>
     */
    @Configuration
    @ConditionalOnProperty(prefix = "aegis.id", name = "backend",
            havingValue = "MYBATIS_REDIS")
    static class SocketRedisExecutorConfiguration {

        /**
         * 默认 Redis 脚本执行器。
         *
         * <p>这是一个短连接 Socket + RESP 实现，支持单机 Redis、密码和
         * database。它不包含连接池、Cluster 或 Sentinel；生产高性能场景
         * 应引入 Jedis / Lettuce / Redisson 适配器，或提供自定义
         * {@link RedisScriptExecutor} Bean。</p>
         */
        @Bean
        @ConditionalOnProperty(prefix = "aegis.id.redis", name = "client",
                havingValue = "socket", matchIfMissing = true)
        @ConditionalOnMissingBean(RedisScriptExecutor.class)
        public RedisScriptExecutor redisScriptExecutor(
                AegisIdProperties properties) {
            AegisIdProperties.Redis redis = properties.getRedis();
            redis.validate();
            return new SocketRedisScriptExecutor(
                    redis.getHost(),
                    redis.getPort(),
                    redis.getPassword(),
                    redis.getDatabase(),
                    redis.getConnectTimeoutMillis(),
                    redis.getReadTimeoutMillis());
        }
    }

}
