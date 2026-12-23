package com.meepio.middleware.aegis.id.admin.audit;

import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Before;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * {@link MyBatisAdminAuditRecorder} 的 H2 集成测试。
 *
 * <p>该测试验证的不是 CRUD，而是审计日志的两个关键契约：</p>
 * <ol>
 *   <li>同一 operationId 的 SUBMITTED / SUCCESS / FAILED 快照必须全部落库，
 *       形成不可覆盖的历史证据；</li>
 *   <li>对控制台暴露的 get/list 只能返回每个 operationId 的最新快照，
 *       避免页面把一次操作展示成多条独立记录。</li>
 * </ol>
 */
public class MyBatisAdminAuditRecorderTest {

    /** 每个 H2 数据库只在单个测试方法内使用，避免测试之间共享脏数据。 */
    private static final String H2_URL = "jdbc:h2:mem:aegis_admin_audit_test;"
            + "DB_CLOSE_DELAY=-1;NON_KEYWORDS=END,START";

    private JdbcDataSource dataSource;
    private MyBatisAdminAuditRecorder recorder;

    @Before
    public void setUp() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL(H2_URL);
        dataSource.setUser("sa");
        dataSource.setPassword("");

        // H2 内存库在同一 JVM 内可能被上个测试方法留下对象，这里显式清空，
        // 保证每个用例都从与生产初始化等价的空 schema 开始。
        Connection connection = dataSource.getConnection();
        try {
            connection.createStatement().execute("DROP ALL OBJECTS");
            ScriptUtils.executeSqlScript(connection, new EncodedResource(
                    new ClassPathResource("schema-h2.sql"),
                    StandardCharsets.UTF_8.name()));
        } finally {
            connection.close();
        }

        SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        SqlSessionFactory sessionFactory = factoryBean.getObject();
        SqlSessionTemplate sessionTemplate =
                new SqlSessionTemplate(sessionFactory);
        TransactionTemplate transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource));
        recorder = new MyBatisAdminAuditRecorder(
                sessionTemplate, transactionTemplate);
    }

    /**
     * 同一操作写入多个快照时，DB 保留完整历史，查询接口只返回最新状态。
     *
     * <p>执行流程：</p>
 * <ol>
 *   <li>写入 op-001 的 SUBMITTED 快照；</li>
 *   <li>写入 op-001 的 SUCCESS 快照；</li>
 *   <li>get/list 应看到 SUCCESS；</li>
 *   <li>直接查表应看到两条历史，证明没有覆盖。</li>
 * </ol>
     */
    @Test
    public void shouldAppendSnapshotsAndReturnOnlyLatestForQueries() throws Exception {
        AdminAuditRecord submitted = new AdminAuditRecord(
                "op-001", "CREATE_SCENE", "order", null,
                "operator-1", "LOCAL_TOKEN", "create for test",
                AdminAuditStatus.SUBMITTED, 1000L, null);
        AdminAuditRecord success = submitted.withStatus(
                AdminAuditStatus.SUCCESS, 1100L, "scene created");

        recorder.record(submitted);
        recorder.record(success);

        assertEquals(AdminAuditStatus.SUCCESS, recorder.get("op-001").getStatus());
        assertEquals("scene created", recorder.get("op-001").getMessage());
        assertEquals(1, recorder.list(10).size());
        assertEquals("op-001", recorder.list(10).get(0).getOperationId());
        assertEquals(2, countAuditRows("op-001"));
    }

    /**
     * list 按业务时间倒序返回不同操作的最新快照。
     *
     * <p>这里刻意让写入顺序和业务时间相反，验证排序来自 timestampMillis，
     * 而不是插入顺序。事故排查时，值班最先看到的必须是最近一次操作。</p>
     */
    @Test
    public void shouldListLatestSnapshotsByBusinessTimeDesc() {
        recorder.record(new AdminAuditRecord(
                "op-old", "FREEZE_SLOT", "order", 3,
                "operator-1", "LOCAL_TOKEN", "old operation",
                AdminAuditStatus.SUCCESS, 1000L, "done"));
        recorder.record(new AdminAuditRecord(
                "op-new", "RESUME_SLOT", "order", 3,
                "operator-2", "SSO", "new operation",
                AdminAuditStatus.SUCCESS, 2000L, "done"));

        List<AdminAuditRecord> records = recorder.list(10);

        assertEquals(2, records.size());
        assertEquals("op-new", records.get(0).getOperationId());
        assertEquals("op-old", records.get(1).getOperationId());
        assertEquals(1, recorder.list(1).size());
        assertEquals("op-new", recorder.list(1).get(0).getOperationId());
    }

    /** 不存在的 operationId 与空 operationId 都不能抛异常或伪造记录。 */
    @Test
    public void shouldReturnNullForMissingOperation() {
        assertNull(recorder.get("missing"));
        assertNull(recorder.get(null));
        assertEquals(0, recorder.list(10).size());
    }

    /** 直接统计表行数，验证“追加日志”没有被查询层悄悄覆盖。 */
    private int countAuditRows(String operationId) throws Exception {
        Connection connection = dataSource.getConnection();
        try {
            Statement statement = connection.createStatement();
            ResultSet resultSet = statement.executeQuery(
                    "SELECT COUNT(*) FROM id_admin_audit_record "
                            + "WHERE operation_id = '" + operationId + "'");
            resultSet.next();
            return resultSet.getInt(1);
        } finally {
            connection.close();
        }
    }
}
