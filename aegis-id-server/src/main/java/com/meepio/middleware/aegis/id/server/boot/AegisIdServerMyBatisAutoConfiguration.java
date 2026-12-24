package com.meepio.middleware.aegis.id.server.boot;

import com.meepio.middleware.aegis.id.boot.AegisIdAutoConfiguration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Aegis ID Server 的最小 MyBatis 装配。
 *
 * <p>SDK starter 保持“不隐式创建 DataSource”的原则；server 是独立部署单元，
 * 通过 AegisIdServerDataSourceAutoConfiguration 显式创建 DataSource 后，
 * 如果宿主没有自定义 MyBatis Bean，这里补齐最小装配，供主自动配置创建
 * DB 权威层。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>等待 server 显式 DataSource 装配或宿主已有 DataSource；</li>
 *   <li>用该 DataSource 创建 SqlSessionFactory；</li>
 *   <li>创建事务友好的 SqlSessionTemplate；</li>
 *   <li>在 Aegis ID 主自动配置之前完成，使 MYBATIS_REDIS 权威层能检测到
 *       SqlSessionTemplate；</li>
 *   <li>已有 SqlSessionFactory / SqlSessionTemplate 时全部复用。</li>
 * </ol>
 */
@Configuration(proxyBeanMethods = false)
@AutoConfigureAfter(name = {
        // Boot 2 / Boot 3 的 DataSource 自动配置类。
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
        // Boot 4 调整了 JDBC 自动配置包名；类不存在时该排序项会被忽略。
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
})
@AutoConfigureBefore(AegisIdAutoConfiguration.class)
@ConditionalOnClass({SqlSessionFactoryBean.class, SqlSessionTemplate.class})
@ConditionalOnBean(DataSource.class)
public class AegisIdServerMyBatisAutoConfiguration {

    /**
     * 创建缺失的 SqlSessionFactory。
     *
     * <p>不额外注册 Mapper：Aegis ID 权威实现使用注解 SQL 和
     * SqlSessionTemplate 直接执行，避免对宿主 Mapper 扫描规则产生副作用。</p>
     *
     * @param dataSource Spring 管理的数据源
     * @return MyBatis SqlSessionFactory
     * @throws Exception MyBatis 初始化失败时原样抛出，阻止服务带病启动
     */
    @Bean
    @ConditionalOnMissingBean(SqlSessionFactory.class)
    public SqlSessionFactory aegisIdServerSqlSessionFactory(
            DataSource dataSource) throws Exception {
        SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        return factoryBean.getObject();
    }

    /**
     * 创建缺失的 SqlSessionTemplate。
     *
     * <p>SqlSessionTemplate 把会话生命周期交给 Spring 事务，因此授权边界推进、
     * 幂等授权写入和审计写入可以在同一个 DB 事务中提交或回滚。</p>
     *
     * @param factory SqlSessionFactory
     * @return 线程安全、事务感知的 SqlSessionTemplate
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(SqlSessionTemplate.class)
    public SqlSessionTemplate aegisIdServerSqlSessionTemplate(
            SqlSessionFactory factory) {
        return new SqlSessionTemplate(factory);
    }
}
