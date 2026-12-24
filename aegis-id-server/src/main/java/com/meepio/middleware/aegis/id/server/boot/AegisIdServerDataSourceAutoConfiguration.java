package com.meepio.middleware.aegis.id.server.boot;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * Aegis ID Server 的显式 DataSource 装配。
 *
 * <p>SDK starter 不隐式创建 DataSource。server 作为独立部署单元，只有当
 * {@code spring.datasource.enabled=true} 时才创建连接池，避免 MEMORY 冒烟或
 * 宿主已有数据源时产生多余连接。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>确认 Hikari 在 classpath 且 {@code spring.datasource.enabled=true}；</li>
 *   <li>宿主已有 DataSource 时完全复用，不创建连接池；</li>
 *   <li>从 Spring Environment 读取 JDBC URL、账号和连接池边界；</li>
 *   <li>创建 HikariDataSource；</li>
 *   <li>缺失事务管理器时创建 DataSourceTransactionManager；</li>
 *   <li>所有 Bean 在 Aegis ID 主自动配置前完成，供 DB 权威层装配。</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@AutoConfigureBefore({AegisIdAutoConfiguration.class,
        AegisIdServerMyBatisAutoConfiguration.class})
@ConditionalOnClass(HikariDataSource.class)
@ConditionalOnProperty(prefix = "spring.datasource", name = "enabled",
        havingValue = "true")
public class AegisIdServerDataSourceAutoConfiguration {

    /**
     * 创建缺失的 Hikari DataSource。
     *
     * <p>URL 和用户名必须显式提供。这里不设置默认 MySQL 地址，防止错误环境
     * 意外连到生产库。</p>
     *
     * @param environment Spring 环境配置
     * @return Hikari 连接池
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(DataSource.class)
    public DataSource aegisIdServerDataSource(Environment environment) {
        String url = environment.getProperty("spring.datasource.url");
        String username = environment.getProperty("spring.datasource.username");
        String password = environment.getProperty("spring.datasource.password");
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalStateException(
                    "spring.datasource.url must not be blank when datasource is enabled");
        }
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalStateException(
                    "spring.datasource.username must not be blank when datasource is enabled");
        }

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(getInteger(environment,
                "spring.datasource.hikari.maximum-pool-size", 10));
        config.setMinimumIdle(getInteger(environment,
                "spring.datasource.hikari.minimum-idle", 2));
        config.setConnectionTimeout(getLong(environment,
                "spring.datasource.hikari.connection-timeout", 3000L));
        config.setValidationTimeout(getLong(environment,
                "spring.datasource.hikari.validation-timeout", 2000L));
        config.setMaxLifetime(getLong(environment,
                "spring.datasource.hikari.max-lifetime", 900000L));
        return new HikariDataSource(config);
    }

    /**
     * 创建缺失的事务管理器。
     *
     * <p>DB 权威层的授权边界推进、幂等授权写入和审计写入必须在同一事务内
     * 完成；事务管理器是 {@code MYBATIS_REDIS} 模式的硬依赖。</p>
     *
     * @param dataSource 数据源
     * @return 基于 DataSource 的 Spring 事务管理器
     */
    @Bean
    @ConditionalOnMissingBean(PlatformTransactionManager.class)
    public PlatformTransactionManager aegisIdServerTransactionManager(
            DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    /** 读取整数配置，非法值直接失败，避免连接池边界被静默忽略。 */
    private int getInteger(Environment environment, String key, int defaultValue) {
        String value = environment.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException error) {
            throw new IllegalStateException(key + " must be an integer", error);
        }
    }

    /** 读取 long 配置，非法值直接失败，避免超时边界被静默忽略。 */
    private long getLong(Environment environment, String key, long defaultValue) {
        String value = environment.getProperty(key);
        if (value == null || value.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException error) {
            throw new IllegalStateException(key + " must be a long", error);
        }
    }
}
