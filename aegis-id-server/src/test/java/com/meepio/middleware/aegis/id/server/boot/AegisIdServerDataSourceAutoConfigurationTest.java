package com.meepio.middleware.aegis.id.server.boot;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.After;
import org.junit.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.env.MockEnvironment;

import javax.sql.DataSource;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/** 显式 DataSource 装配测试。 */
public class AegisIdServerDataSourceAutoConfigurationTest {
    private AnnotationConfigApplicationContext context;

    @After
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void shouldCreateHikariDataSourceAndTransactionManager() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("spring.datasource.enabled", "true");
        environment.setProperty("spring.datasource.url",
                "jdbc:h2:mem:aegis-datasource;DB_CLOSE_DELAY=-1");
        environment.setProperty("spring.datasource.username", "sa");
        environment.setProperty("spring.datasource.password", "");
        environment.setProperty("spring.datasource.hikari.maximum-pool-size", "3");
        environment.setProperty("spring.datasource.hikari.minimum-idle", "1");

        context = new AnnotationConfigApplicationContext();
        context.setEnvironment(environment);
        context.register(AegisIdServerDataSourceAutoConfiguration.class);
        context.refresh();

        HikariDataSource dataSource = context.getBean(HikariDataSource.class);
        assertEquals(3, dataSource.getMaximumPoolSize());
        assertEquals(1, dataSource.getMinimumIdle());
        assertNotNull(context.getBean(DataSourceTransactionManager.class));
        assertNotNull(context.getBean(DataSource.class));
    }

    public void shouldFailWhenUrlMissing() {
        StandardEnvironment environment = new StandardEnvironment();
        // 通过系统属性打开开关，但不提供 JDBC URL。
        System.setProperty("spring.datasource.enabled", "true");
        try {
            context = new AnnotationConfigApplicationContext();
            context.setEnvironment(environment);
            context.register(AegisIdServerDataSourceAutoConfiguration.class);
            context.refresh();
            throw new AssertionError("Datasource creation should fail when URL is missing");
        } catch (BeanCreationException expected) {
            // AnnotationConfigApplicationContext 会把 Bean 工厂中的业务异常包装为
            // BeanCreationException；这里必须校验根因，避免只捕获“任意启动失败”。
            Throwable cause = expected.getCause();
            assertEquals(IllegalStateException.class, cause.getClass());
            assertEquals(
                    "spring.datasource.url must not be blank when datasource is enabled",
                    cause.getMessage());
        } finally {
            System.clearProperty("spring.datasource.enabled");
        }
    }
}
