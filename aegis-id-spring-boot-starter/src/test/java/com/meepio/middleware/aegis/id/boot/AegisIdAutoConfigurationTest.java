package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.reconcile.CompositeReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationMetrics;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ScheduledReconciliationService;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.mybatis.MyBatisReconciliationReportStore;
import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.SocketRedisScriptExecutor;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.After;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Spring Boot 自动装配测试。
 *
 * <p>分层后端测试使用真实的 MyBatis + H2 + Redis 脚本执行器抽象。
 * 目的不是压测性能，而是验证装配后的组件满足发号协议：</p>
 *
 * <ul>
 *   <li>DB 授权边界先持久化；</li>
 *   <li>Redis 只从已安装授权中拆小批；</li>
 *   <li>JVM 启动时先恢复未确认 alloc_id，再开始发号。</li>
 * </ul>
 */
public class AegisIdAutoConfigurationTest {
    private ConfigurableApplicationContext context;

    @After
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void shouldAutoConfigureMemoryBackend() {
        context = run(EmptyConfiguration.class, "aegis.id.backend=MEMORY");

        AegisIdService service = context.getBean(AegisIdService.class);
        service.createScene("memory-order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("memory-order", 3, 1L, 1L, "owner");
        service.authorize("memory-order", 3, "memory-range-001", 1000L,
                "owner", "memory-fingerprint");
        assertEquals(3L << 55, service.nextId("memory-order", 3));
    }

    @Test
    public void shouldAutoConfigureMybatisRedisBackend() {
        context = run(MybatisRedisTestConfiguration.class,
                "aegis.id.backend=MYBATIS_REDIS",
                "aegis.id.alloc-batch-size=10",
                "aegis.id.consumer=starter-test",
                "aegis.id.intent-directory=" + System.getProperty("java.io.tmpdir")
                        + "/aegis-id-starter-test-intents");

        AegisIdService service = context.getBean(AegisIdService.class);
        service.createScene("layered-order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("layered-order", 3, 1L, 1L, "owner");
        service.authorize("layered-order", 3, "starter-range-001", 1000L,
                "owner", "starter-fingerprint");
        assertEquals(3L << 55, service.nextId("layered-order", 3));
        assertNotNull(service.listRangeGrants("layered-order"));
    }

    /**
     * 验证宿主应用未提供 Redis 客户端时，Boot 自动装配会创建内置 Socket 执行器。
     *
     * <p>这里只验证组件类型和配置绑定，不建立 Redis 连接；真实的协议编码和解析
     * 由 {@code SocketRedisScriptExecutorTest} 使用本地模拟 Redis 服务覆盖。</p>
     */
    @Test
    public void shouldCreateSocketRedisExecutorWhenNoCustomExecutor() {
        context = run(MybatisWithoutRedisTestConfiguration.class,
                "aegis.id.backend=MYBATIS_REDIS",
                "aegis.id.consumer=starter-socket-test",
                "aegis.id.intent-directory=" + System.getProperty("java.io.tmpdir")
                        + "/aegis-id-starter-socket-test-intents",
                "aegis.id.redis.host=127.0.0.1",
                "aegis.id.redis.port=6379",
                "aegis.id.redis.database=2");

        SocketRedisScriptExecutor executor =
                context.getBean(SocketRedisScriptExecutor.class);
        assertNotNull(executor);
    }

    @Test
    public void shouldExposeReadOnlyHealthWithoutTarget() throws Exception {
        context = run(HealthConfiguration.class, "aegis.id.backend=MEMORY");

        // 健康检查需要同时兼容 Boot 2/3 的 actuate.health 和 Boot 4 的
        // health.contributor API。测试使用反射读取结果，避免测试源码绑定
        // 单一 Spring Boot 版本的类型。
        Object indicator = context.getBean("aegisIdHealthIndicator");
        Object health = invokeHealth(indicator);

        assertEquals("UP", readStatusCode(health));
        assertEquals("MEMORY", readDetails(health).get("backend"));
        assertEquals(Boolean.FALSE, readDetails(health).get("targetConfigured"));
    }

    /**
     * 调用任意 Boot 版本健康指示器的 health() 方法。
     *
     * @param indicator 自动装配出的健康指示器
     * @return 对应版本的 Health 对象
     */
    private Object invokeHealth(Object indicator) throws Exception {
        Method method = indicator.getClass().getMethod("health");
        return method.invoke(indicator);
    }

    /**
     * 读取任意 Boot 版本 Health 的状态码。
     *
     * @param health 健康结果
     * @return UP / DOWN / OUT_OF_SERVICE 字符串
     */
    private String readStatusCode(Object health) throws Exception {
        Object status = health.getClass().getMethod("getStatus").invoke(health);
        return String.valueOf(status.getClass().getMethod("getCode").invoke(status));
    }

    /**
     * 读取任意 Boot 版本 Health 的详情。
     *
     * @param health 健康结果
     * @return 详情 map
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> readDetails(Object health) throws Exception {
        return (Map<String, Object>) health.getClass()
                .getMethod("getDetails")
                .invoke(health);
    }

    @Test
    public void shouldWrapNextIdWithMicrometerMetrics() {
        context = run(MetricsConfiguration.class, "aegis.id.backend=MEMORY");

        AegisIdService service = context.getBean(AegisIdService.class);
        service.createScene("metrics-order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot("metrics-order", 3, 1L, 1L, "owner");
        service.authorize("metrics-order", 3, "metrics-range-001", 1000L,
                "owner", "metrics-fingerprint");
        assertEquals(3L << 55, service.nextId("metrics-order", 3));

        MeterRegistry registry = context.getBean(SimpleMeterRegistry.class);
        assertEquals(1.0, registry.get("aegis.id.next.result")
                .tag("result", "success").counter().count(), 0.0);
        assertEquals(1L, registry.get("aegis.id.next.duration").timer().count());
    }

    @Test
    public void shouldStartScheduledReconciliationWhenExplicitlyEnabled() {
        context = run(MybatisRedisTestConfiguration.class,
                "aegis.id.backend=MYBATIS_REDIS",
                "aegis.id.consumer=starter-reconciliation-test",
                "aegis.id.intent-directory=" + System.getProperty("java.io.tmpdir")
                        + "/aegis-id-starter-reconciliation-test-intents",
                "aegis.id.reconciliation.enabled=true",
                "aegis.id.reconciliation.initial-delay-millis=3600000",
                "aegis.id.reconciliation.period-millis=3600000",
                "aegis.id.reconciliation.targets[0].scene-id=layered-order",
                "aegis.id.reconciliation.targets[0].slot-id=3");

        assertNotNull(context.getBean(SegmentReconciler.class));
        ReconciliationReportStore reportStore =
                context.getBean(ReconciliationReportStore.class);
        assertTrue(reportStore instanceof MyBatisReconciliationReportStore);
        assertTrue(context.getBean(
                com.meepio.middleware.aegis.id.core.reconcile.ScheduledReconciliationService.class)
                .isStarted());
    }

    /**
     * 验证宿主自定义对账报告存储优先于自动装配的 DB 存储。
     *
     * <p>平台允许把报告写入审计库、数仓或公司统一观测平台。自动装配不能
     * 因为检测到 MyBatis 就强行覆盖宿主实现。</p>
     */
    @Test
    public void shouldKeepCustomReconciliationReportStoreWhenHostProvidesOne() {
        context = run(CustomReconciliationStoreConfiguration.class,
                "aegis.id.backend=MYBATIS_REDIS",
                "aegis.id.consumer=starter-custom-report-test",
                "aegis.id.intent-directory=" + System.getProperty("java.io.tmpdir")
                        + "/aegis-id-starter-custom-report-test-intents",
                "aegis.id.reconciliation.enabled=true",
                "aegis.id.reconciliation.initial-delay-millis=3600000",
                "aegis.id.reconciliation.period-millis=3600000",
                "aegis.id.reconciliation.targets[0].scene-id=layered-order",
                "aegis.id.reconciliation.targets[0].slot-id=3");

        ReconciliationReportStore reportStore =
                context.getBean(ReconciliationReportStore.class);

        assertTrue(reportStore instanceof InMemoryReconciliationReportStore);
    }

    /**
     * 验证开启定时对账时，默认内存报告存储和 Micrometer 指标适配器会同时装配。
     *
     * <p>测试提供最小 authority / allocator Bean，只验证组件装配，不在启动阶段
     * 执行真实对账，避免测试依赖外部 DB 或 Redis。</p>
     */
    @Test
    public void shouldCreateReconciliationReportStoreAndMetrics() {
        context = run(ReconciliationMetricsConfiguration.class,
                "aegis.id.reconciliation.enabled=true",
                "aegis.id.reconciliation.initial-delay-millis=3600000",
                "aegis.id.reconciliation.period-millis=3600000",
                "aegis.id.reconciliation.targets[0].scene-id=order",
                "aegis.id.reconciliation.targets[0].slot-id=3");

        assertNotNull(context.getBean(ReconciliationReportStore.class));
        ReconciliationMetrics metrics = context.getBean(ReconciliationMetrics.class);
        assertTrue(metrics instanceof MicrometerReconciliationMetrics);
        assertNotNull(context.getBean(SimpleMeterRegistry.class));
    }

    /**
     * 验证多个对账监听器会被汇总为 Composite，而不是让 Spring 因多个候选
     * Bean 注入失败。
     *
     * <p>这是自动冻结闭环的装配前提：公司告警适配器和
     * CriticalReconciliationFreezeListener 必须同时收到同一份 CRITICAL 报告。
     * 测试通过反射检查 ScheduledReconciliationService -> ReconciliationJob ->
     * listener 链路，避免启动一个真实定时任务来触发外部依赖。</p>
     */
    @Test
    public void shouldComposeAllReconciliationAlertListeners() {
        context = run(MultipleReconciliationListenersConfiguration.class,
                "aegis.id.reconciliation.enabled=true",
                "aegis.id.reconciliation.initial-delay-millis=3600000",
                "aegis.id.reconciliation.period-millis=3600000",
                "aegis.id.reconciliation.targets[0].scene-id=order",
                "aegis.id.reconciliation.targets[0].slot-id=3");

        ScheduledReconciliationService scheduled =
                context.getBean(ScheduledReconciliationService.class);
        Object job = ReflectionTestUtils.getField(scheduled, "job");
        Object injectedListener = ReflectionTestUtils.getField(job, "listener");

        assertTrue(injectedListener instanceof CompositeReconciliationAlertListener);
        assertEquals(2,
                ((CompositeReconciliationAlertListener) injectedListener)
                        .getListeners().size());
    }

    private static ConfigurableApplicationContext run(Class<?> configuration,
            String... properties) {
        SpringApplication application = new SpringApplication(configuration);
        application.setWebApplicationType(WebApplicationType.NONE);

        // SpringApplication.run(String...) 接收的是命令行参数。Spring Boot 只会把
        // “--name=value” 形式的参数绑定到 Environment；裸的 “name=value” 会被忽略。
        // 早期测试没加前缀，导致分层后端测试实际退化成了默认 MEMORY 后端。
        List<String> arguments = new ArrayList<String>();
        for (String property : properties) {
            arguments.add("--" + property);
        }
        return application.run(arguments.toArray(new String[arguments.size()]));
    }

    @Configuration
    @ImportAutoConfiguration(AegisIdAutoConfiguration.class)
    static class EmptyConfiguration {
    }

    /**
     * 健康检查测试配置：同时引入核心装配和两套健康自动装配。
     *
     * <p>Boot 2/3 与 Boot 4 的健康 API 不同。测试通过条件装配自动选择
     * 当前 classpath 上可用的那套适配器。</p>
     */
    @Configuration
    @ImportAutoConfiguration({AegisIdAutoConfiguration.class,
            AegisIdHealthAutoConfiguration.class,
            AegisIdBoot4HealthAutoConfiguration.class})
    static class HealthConfiguration {
    }

    /**
     * 指标测试配置：提供最小 Micrometer Registry，验证 nextId 自动埋点。
     */
    @Configuration
    @ImportAutoConfiguration({AegisIdAutoConfiguration.class,
            AegisIdMetricsAutoConfiguration.class})
    static class MetricsConfiguration {
        @Bean
        public SimpleMeterRegistry simpleMeterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    /**
     * 对账指标测试配置。
     *
     * <p>提供一个同时实现 AegisIdService 与 AegisIdAuthority 的单一内存
     * Bean，并补充最小 allocator，使 SegmentReconciler、默认报告存储和指标
     * 适配器可以被自动装配；initial delay 设置为 1 小时，
     * 避免测试进程运行期间触发真实任务。</p>
     */
    @Configuration
    @ImportAutoConfiguration({AegisIdAutoConfiguration.class,
            AegisIdMetricsAutoConfiguration.class})
    static class ReconciliationMetricsConfiguration {
        /** 同一个实例同时以 AegisIdService / AegisIdAuthority 类型暴露。 */
        private final InMemoryAegisIdService sharedService =
                new InMemoryAegisIdService(new AegisIdSettings());
        private final SimpleMeterRegistry sharedRegistry = new SimpleMeterRegistry();

        @Bean
        public SimpleMeterRegistry simpleMeterRegistry() {
            return sharedRegistry;
        }

        @Bean
        public AegisIdAuthority aegisIdAuthority() {
            return sharedService;
        }

        /**
         * 提供一个不实现 AegisIdAuthority 的服务 Bean。
         *
         * <p>这样容器中只有一个 authority 定义；同时满足 AegisIdService 的
         * ConditionalOnMissingBean，阻止自动配置再创建一个内存服务。</p>
         */
        @Bean
        public AegisIdService aegisIdService() {
            return new MetricsAegisIdService(sharedService, sharedRegistry);
        }

        @Bean
        public SegmentAllocator segmentAllocator() {
            return new DefaultSegmentAllocator(new InMemoryAtomicSegmentStore());
        }
    }

    /**
     * 多监听器装配测试配置。
     *
     * <p>两个监听器模拟“公司告警适配器 + 自动冻结适配器”。由于它们都是用户
     * Bean，默认日志监听器会退让；这里重点是验证 Boot 不再限制只能注入一个
     * ReconciliationAlertListener。</p>
     */
    @Configuration
    @ImportAutoConfiguration(AegisIdAutoConfiguration.class)
    static class MultipleReconciliationListenersConfiguration {
        private final InMemoryAegisIdService sharedService =
                new InMemoryAegisIdService(new AegisIdSettings());
        private final SimpleMeterRegistry sharedRegistry = new SimpleMeterRegistry();

        @Bean
        public AegisIdAuthority aegisIdAuthority() {
            return sharedService;
        }

        @Bean
        public AegisIdService aegisIdService() {
            // 使用不实现 AegisIdAuthority 的装饰器暴露 AegisIdService，
            // 避免同一个内存实例产生两个 authority 候选 Bean。
            return new MetricsAegisIdService(sharedService, sharedRegistry);
        }

        @Bean
        public SegmentAllocator segmentAllocator() {
            return new DefaultSegmentAllocator(new InMemoryAtomicSegmentStore());
        }

        @Bean
        public ReconciliationAlertListener firstAlertListener() {
            return new NoOpListener();
        }

        @Bean
        public ReconciliationAlertListener secondAlertListener() {
            return new NoOpListener();
        }
    }

    /** 不执行任何动作的监听器，仅用于验证 Composite 装配。 */
    private static final class NoOpListener implements ReconciliationAlertListener {
        @Override
        public void onReport(ReconciliationReport report) {
            // no-op
        }

        @Override
        public void onError(String sceneId, int slotId, RuntimeException error) {
            // no-op
        }
    }

    /**
     * 模拟一个已经完成 MyBatis 初始化的宿主应用。
     *
     * <p>Aegis ID 不自动创建 DataSource，也不猜应用的事务管理器。宿主应用必须
     * 提供与业务事务一致的 {@code SqlSessionTemplate}，否则自动装配直接失败，
     * 避免出现 DB 授权和业务数据使用两个不同事务边界的隐患。</p>
     */
    @Configuration
    @ImportAutoConfiguration(AegisIdAutoConfiguration.class)
    static class MybatisRedisTestConfiguration {
        @Bean
        public JdbcDataSource dataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setURL("jdbc:h2:mem:aegis_id_starter;"
                    + "DB_CLOSE_DELAY=-1;NON_KEYWORDS=END,START");
            dataSource.setUser("sa");
            dataSource.setPassword("");
            return dataSource;
        }

        @Bean
        public SqlSessionTemplate sqlSessionTemplate(JdbcDataSource dataSource)
                throws Exception {
            initializeDatabaseSchema(dataSource);

            SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(dataSource);
            SqlSessionFactory sessionFactory = factoryBean.getObject();
            return new SqlSessionTemplate(sessionFactory);
        }

        @Bean
        public PlatformTransactionManager transactionManager(JdbcDataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        public InMemoryRedisScriptExecutor redisScriptExecutor() {
            return new InMemoryRedisScriptExecutor();
        }

        private static void initializeDatabaseSchema(JdbcDataSource dataSource)
                throws Exception {
            Connection connection = dataSource.getConnection();
            try {
                connection.createStatement().execute("DROP ALL OBJECTS");
                ScriptUtils.executeSqlScript(connection, new EncodedResource(
                        new ClassPathResource("schema-h2.sql"),
                        StandardCharsets.UTF_8.name()));
            } finally {
                connection.close();
            }
        }
    }

    /**
     * 与 {@link MybatisRedisTestConfiguration} 相同的 MyBatis 环境，但不提供
     * RedisScriptExecutor，用于触发内置 Socket 执行器的默认装配。
     */
    @Configuration
    @ImportAutoConfiguration(AegisIdAutoConfiguration.class)
    static class MybatisWithoutRedisTestConfiguration {
        @Bean
        public JdbcDataSource dataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setURL("jdbc:h2:mem:aegis_id_starter_socket;"
                    + "DB_CLOSE_DELAY=-1;NON_KEYWORDS=END,START");
            dataSource.setUser("sa");
            dataSource.setPassword("");
            return dataSource;
        }

        @Bean
        public SqlSessionTemplate sqlSessionTemplate(JdbcDataSource dataSource)
                throws Exception {
            initializeDatabaseSchema(dataSource);

            SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(dataSource);
            SqlSessionFactory sessionFactory = factoryBean.getObject();
            return new SqlSessionTemplate(sessionFactory);
        }

        @Bean
        public PlatformTransactionManager transactionManager(JdbcDataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        private static void initializeDatabaseSchema(JdbcDataSource dataSource)
                throws Exception {
            Connection connection = dataSource.getConnection();
            try {
                connection.createStatement().execute("DROP ALL OBJECTS");
                ScriptUtils.executeSqlScript(connection, new EncodedResource(
                        new ClassPathResource("schema-h2.sql"),
                        StandardCharsets.UTF_8.name()));
            } finally {
                connection.close();
            }
        }
    }

    /**
     * 复用真实 MyBatis / H2 环境，同时显式提供自定义报告存储。
     *
     * <p>这里的内存存储只是占位，用于验证覆盖顺序；生产语义上它代表
     * 宿主接入的审计平台适配器。</p>
     */
    @Configuration
    @ImportAutoConfiguration(AegisIdAutoConfiguration.class)
    @Import(MybatisRedisTestConfiguration.class)
    static class CustomReconciliationStoreConfiguration {
        @Bean
        public ReconciliationReportStore customReconciliationReportStore() {
            return new InMemoryReconciliationReportStore(10);
        }
    }
}
