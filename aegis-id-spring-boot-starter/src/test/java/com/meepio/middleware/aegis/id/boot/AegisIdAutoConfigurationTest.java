package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.redis.InMemoryRedisScriptExecutor;
import com.meepio.middleware.aegis.id.redis.SocketRedisScriptExecutor;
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
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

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
}
