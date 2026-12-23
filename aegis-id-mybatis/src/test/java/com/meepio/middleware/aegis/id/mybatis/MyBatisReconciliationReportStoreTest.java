package com.meepio.middleware.aegis.id.mybatis;

import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionRecord;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Before;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * DB 持久化对账报告存储的 H2 集成测试。
 *
 * <p>执行流程验证重点：</p>
 * <ol>
 *   <li>写入摘要和差异明细后，能按 reportId 恢复完整领域对象；</li>
 *   <li>同一 reportId 重复写入时，旧明细整体覆盖，不追加；</li>
 *   <li>列表查询只依赖摘要索引条件，能按时间倒序并正确过滤；</li>
 *   <li>失败记录不携带差异明细，但仍能持久化并恢复 errorMessage。</li>
 * </ol>
 */
public class MyBatisReconciliationReportStoreTest {
    private MyBatisReconciliationReportStore store;

    /**
     * 为每个测试创建独立的 H2 内存库。
     *
     * <p>这里显式执行 schema-h2.sql，是为了验证发布脚本中的新表、主键和
     * 外键约束与 Mapper SQL 保持一致；测试库不使用 MyBatis 自动建表。</p>
     */
    @Before
    public void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:aegis_reconciliation_store_test;"
                + "DB_CLOSE_DELAY=-1;NON_KEYWORDS=END,START");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        Connection connection = dataSource.getConnection();
        try {
            connection.createStatement().execute("DROP ALL OBJECTS");
            ScriptUtils.executeSqlScript(connection, new EncodedResource(
                    new FileSystemResource("src/main/resources/schema-h2.sql"),
                    StandardCharsets.UTF_8.name()));
        } finally {
            connection.close();
        }

        SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        SqlSessionFactory sessionFactory = factoryBean.getObject();
        SqlSessionTemplate sessionTemplate = new SqlSessionTemplate(sessionFactory);
        store = new MyBatisReconciliationReportStore(sessionTemplate,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    @Test
    public void shouldPersistAndRestoreSuccessReportWithIssues() {
        List<ReconciliationIssue> issues = Arrays.asList(
                new ReconciliationIssue("REDIS_CURSOR_DELAY", ReconciliationSeverity.WARN,
                        "Redis cursor is behind DB frontier", "1000", "900"),
                new ReconciliationIssue("OBSERVATION_MISSING", ReconciliationSeverity.INFO,
                        "Latest alloc observation is absent", "R-1", null));
        ReconciliationExecutionRecord record = ReconciliationExecutionRecord.success(
                "report-001", new ReconciliationReport("order", 3, 2000L, issues),
                1000L, 2500L);

        store.record(record);
        ReconciliationExecutionRecord restored = store.get("report-001");

        assertEquals("report-001", restored.getReportId());
        assertEquals("order", restored.getSceneId());
        assertEquals(3, restored.getSlotId());
        assertEquals(1000L, restored.getStartedAtMillis());
        assertEquals(2500L, restored.getFinishedAtMillis());
        assertEquals(1500L, restored.getDurationMillis());
        assertEquals(ReconciliationExecutionStatus.SUCCESS, restored.getStatus());
        assertEquals(false, restored.isHealthy());
        assertEquals(false, restored.isCritical());
        assertEquals(1, restored.getInfoCount());
        assertEquals(1, restored.getWarnCount());
        assertEquals(0, restored.getCriticalCount());
        assertEquals(2, restored.getIssueCount());
        assertEquals("REDIS_CURSOR_DELAY", restored.getIssues().get(0).getCode());
        assertEquals(ReconciliationSeverity.WARN,
                restored.getIssues().get(0).getSeverity());
        assertEquals("OBSERVATION_MISSING", restored.getIssues().get(1).getCode());
        assertNull(restored.getErrorMessage());
    }

    @Test
    public void shouldOverwriteOldReportWhenSameReportIdIsRecordedAgain() {
        List<ReconciliationIssue> oldIssues = Collections.singletonList(
                new ReconciliationIssue("OLD_ISSUE", ReconciliationSeverity.WARN,
                        "old", "1", "2"));
        List<ReconciliationIssue> newIssues = Arrays.asList(
                new ReconciliationIssue("NEW_ISSUE_1", ReconciliationSeverity.INFO,
                        "first", "1", "2"),
                new ReconciliationIssue("NEW_ISSUE_2", ReconciliationSeverity.CRITICAL,
                        "second", "3", "4"));

        store.record(ReconciliationExecutionRecord.success("report-002",
                new ReconciliationReport("order", 3, 2000L, oldIssues), 1000L, 2000L));
        store.record(ReconciliationExecutionRecord.success("report-002",
                new ReconciliationReport("order", 3, 3000L, newIssues), 2000L, 3000L));

        ReconciliationExecutionRecord restored = store.get("report-002");

        assertEquals(2, restored.getIssueCount());
        assertEquals("NEW_ISSUE_1", restored.getIssues().get(0).getCode());
        assertEquals("NEW_ISSUE_2", restored.getIssues().get(1).getCode());
        assertTrue(restored.isCritical());
        assertEquals(1, restored.getCriticalCount());
        assertEquals(0, store.list(10, "order", null,
                ReconciliationExecutionStatus.SUCCESS).get(0).getIssues().size());
        assertEquals(0, store.list(10, "other", null, null).size());
    }

    @Test
    public void shouldListReportsWithFiltersAndLatestFirstOrder() {
        store.record(ReconciliationExecutionRecord.failure("report-100",
                "order", 3, 1000L, 1500L, "DB unavailable"));
        store.record(ReconciliationExecutionRecord.success("report-101",
                new ReconciliationReport("payment", 5, 2000L,
                        Collections.<ReconciliationIssue>emptyList()),
                2000L, 2100L));
        store.record(ReconciliationExecutionRecord.success("report-102",
                new ReconciliationReport("order", 3, 3000L,
                        Collections.<ReconciliationIssue>emptyList()),
                3000L, 3100L));

        List<ReconciliationExecutionRecord> all =
                store.list(10, null, null, null);
        List<ReconciliationExecutionRecord> sceneFiltered =
                store.list(10, "order", null, null);
        List<ReconciliationExecutionRecord> slotFiltered =
                store.list(10, null, 5, null);
        List<ReconciliationExecutionRecord> failed =
                store.list(10, null, null, ReconciliationExecutionStatus.FAILED);

        assertEquals(3, all.size());
        assertEquals("report-102", all.get(0).getReportId());
        assertEquals("report-101", all.get(1).getReportId());
        assertEquals("report-100", all.get(2).getReportId());
        assertEquals(2, sceneFiltered.size());
        assertEquals(1, slotFiltered.size());
        assertEquals("payment", slotFiltered.get(0).getSceneId());
        assertEquals(1, failed.size());
        assertEquals("DB unavailable", failed.get(0).getErrorMessage());
        assertEquals(0, failed.get(0).getIssueCount());
        assertNull(store.get("missing-report"));
    }
}
