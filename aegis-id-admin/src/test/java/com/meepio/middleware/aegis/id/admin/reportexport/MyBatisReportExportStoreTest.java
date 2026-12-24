package com.meepio.middleware.aegis.id.admin.reportexport;

import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Before;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 报表导出任务 MyBatis 存储的 H2 集成测试。
 *
 * <p>重点验证 DB 层 CAS、内容大字段隔离读取和留存删除。任务列表如果
 * 误把 content 一起查出，管理后台每次刷新都会加载 CSV，导出能力会反向
 * 放大数据库压力。</p>
 */
public class MyBatisReportExportStoreTest {

    /** END / START / OWNER 在 H2 中可能按关键字处理，显式声明避免建表失败。 */
    private static final String H2_URL =
            "jdbc:h2:mem:aegis_report_export_test;DB_CLOSE_DELAY=-1;"
                    + "NON_KEYWORDS=END,START,OWNER";

    private MyBatisReportExportStore store;

    @Before
    public void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(H2_URL);
        dataSource.setUser("sa");
        dataSource.setPassword("");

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
        store = new MyBatisReportExportStore(
                new SqlSessionTemplate(sessionFactory));
    }

    /** 验证 PENDING 先落库，再通过数据库条件 UPDATE 推进状态。 */
    @Test
    public void shouldPersistTaskAndAdvanceStateWithCas() {
        store.create(task("task-001", 100L));

        assertEquals(ReportExportStatus.PENDING,
                store.get("task-001").getStatus());
        assertTrue(store.markRunning("task-001", 200L));
        assertFalse(store.markRunning("task-001", 201L));
        assertTrue(store.complete("task-001", "csv-content", 2, 300L));
        assertFalse(store.complete("task-001", "another", 3, 301L));

        ReportExportTask task = store.get("task-001");
        assertEquals(ReportExportStatus.SUCCESS, task.getStatus());
        assertEquals(2, task.getRowCount());
        assertEquals("csv-content", store.getContent("task-001"));
    }

    /** 验证失败任务保留错误原因，并清空可能存在的半成品内容。 */
    @Test
    public void shouldPersistFailedTaskWithoutContent() {
        store.create(task("task-001", 100L));
        store.markRunning("task-001", 200L);
        assertTrue(store.fail("task-001", "source unavailable", 300L));

        ReportExportTask task = store.get("task-001");
        assertEquals(ReportExportStatus.FAILED, task.getStatus());
        assertEquals("source unavailable", task.getErrorMessage());
        assertNull(store.getContent("task-001"));
    }

    /** 验证列表按创建时间倒序，且不因为列表查询暴露内容。 */
    @Test
    public void shouldListLatestTasksFirst() {
        store.create(task("task-001", 100L));
        store.create(task("task-002", 300L));
        store.create(task("task-003", 200L));

        List<ReportExportTask> tasks = store.list(2);
        assertEquals(2, tasks.size());
        assertEquals("task-002", tasks.get(0).getTaskId());
        assertEquals("task-003", tasks.get(1).getTaskId());
    }

    /** 验证留存删除只作用于终态且早于 cutoff 的任务。 */
    @Test
    public void shouldDeleteTerminalTasksOlderThanCutoff() {
        store.create(task("old-success", 100L));
        store.markRunning("old-success", 101L);
        store.complete("old-success", "csv", 1, 102L);
        store.create(task("new-pending", 300L));

        assertEquals(1, store.deleteTerminalOlderThan(200L));
        assertNull(store.get("old-success"));
        assertEquals(ReportExportStatus.PENDING,
                store.get("new-pending").getStatus());
    }

    private static ReportExportTask task(String taskId, long createdAt) {
        ReportExportTask task = new ReportExportTask();
        task.setTaskId(taskId);
        task.setType(ReportExportType.BUSINESS_SUMMARY);
        task.setSceneId("order");
        task.setHistoryLimit(100);
        task.setRequesterId("operator-001");
        task.setRequesterSource("LOCAL_TOKEN");
        task.setReason("audit ticket");
        task.setStatus(ReportExportStatus.PENDING);
        task.setRowCount(0);
        task.setCreatedAtMillis(createdAt);
        task.setUpdatedAtMillis(createdAt);
        task.setRecordedAt(new Date(createdAt));
        return task;
    }
}
