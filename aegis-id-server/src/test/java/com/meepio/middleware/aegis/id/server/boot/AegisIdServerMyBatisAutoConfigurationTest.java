package com.meepio.middleware.aegis.id.server.boot;

import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.After;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * Server 最小 MyBatis 装配测试。
 *
 * <p>验证两个部署边界：</p>
 * <ol>
 *   <li>提供 DataSource 时自动补齐 SqlSessionFactory 与 SqlSessionTemplate；</li>
 *   <li>宿主已有 SqlSessionTemplate 时不覆盖宿主配置。</li>
 * </ol>
 */
public class AegisIdServerMyBatisAutoConfigurationTest {
    private AnnotationConfigApplicationContext context;

    @After
    public void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    public void shouldCreateMissingMyBatisBeansWhenDataSourceExists() throws Exception {
        context = new AnnotationConfigApplicationContext();
        context.register(DataSourceConfiguration.class,
                AegisIdServerMyBatisAutoConfiguration.class);
        context.refresh();

        assertNotNull(context.getBean(SqlSessionFactory.class));
        assertNotNull(context.getBean(SqlSessionTemplate.class));
    }

    @Test
    public void shouldReuseHostSqlSessionTemplate() throws Exception {
        context = new AnnotationConfigApplicationContext();
        context.register(DataSourceConfiguration.class,
                HostMyBatisConfiguration.class,
                AegisIdServerMyBatisAutoConfiguration.class);
        context.refresh();

        SqlSessionTemplate expected = context.getBean("hostSqlSessionTemplate",
                SqlSessionTemplate.class);
        assertSame(expected, context.getBean(SqlSessionTemplate.class));
    }

    /** 测试用 H2 DataSource。 */
    @Configuration
    static class DataSourceConfiguration {
        @Bean
        public DataSource dataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setUrl("jdbc:h2:mem:aegis-server-mybatis;DB_CLOSE_DELAY=-1");
            dataSource.setUser("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }

    /** 模拟宿主已有 MyBatis 配置。 */
    @Configuration
    static class HostMyBatisConfiguration {
        @Bean
        public SqlSessionTemplate hostSqlSessionTemplate() throws Exception {
            SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
            factoryBean.setDataSource(dataSource());
            return new SqlSessionTemplate(factoryBean.getObject());
        }

        @Bean
        public DataSource dataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setUrl("jdbc:h2:mem:aegis-host-mybatis;DB_CLOSE_DELAY=-1");
            dataSource.setUser("sa");
            dataSource.setPassword("");
            return dataSource;
        }
    }
}
