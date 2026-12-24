package com.meepio.middleware.aegis.id.admin.business;

import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReport;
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
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * 业务抽样对账报告 MyBatis 存储的 H2 集成测试。
 *
 * <p>验证 DB 持久化不能只保存摘要：详情页必须能还原完整差异列表，列表
 * 必须能按时间倒序过滤。否则事故复盘时只能看到“有 CRITICAL”，却无法
 * 定位是哪条业务样本触发了差异。</p>
 */
public class MyBatisBusinessIdSampleReportStoreTest {

    /** 每个测试方法独立 H2 数据库，避免历史报告污染断言。 */
    private static final String H2_URL =
            "jdbc:h2:mem:aegis_business_report_test;DB_CLOSE_DELAY=-1;"
                    + "NON_KEYWORDS=END,START,OWNER";

    private MyBatisBusinessIdSampleReportStore store;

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
        SqlSessionTemplate sessionTemplate =
                new SqlSessionTemplate(sessionFactory);
        TransactionTemplate transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource));
        store = new MyBatisBusinessIdSampleReportStore(
                sessionTemplate, transactionTemplate);
    }

    @Test
    public void shouldPersistReportAndRestoreIssues() {
        store.record(report("report-001", "order", 100L));

        BusinessIdSampleReport loaded = store.get("report-001");
        assertEquals("order", loaded.getSceneId());
        assertEquals(IdMode.UNIQUE_TREND, loaded.getMode());
        assertEquals("order-db", loaded.getSourceName());
        assertEquals(2, loaded.getSampleCount());
        assertEquals(100L, loaded.getCheckedAtMillis());
        assertEquals(2, loaded.getIssueCount());
        assertEquals(1, loaded.getInfoCount());
        assertEquals(1, loaded.getCriticalCount());
        assertEquals("SAMPLE_INFO", loaded.getIssues().get(0).getCode());
        assertEquals("BUSINESS_ID_OUT_OF_RANGE",
                loaded.getIssues().get(1).getCode());
        assertNull(store.get("missing"));
    }

    @Test
    public void shouldListLatestFirstAndFilterScene() {
        store.record(report("report-001", "order", 100L));
        store.record(report("report-002", "payment", 200L));
        store.record(report("report-003", "order", 300L));

        List<BusinessIdSampleReport> all = store.list(10, null);
        assertEquals(3, all.size());
        assertEquals("report-003", all.get(0).getReportId());
        assertEquals("report-002", all.get(1).getReportId());
        assertEquals("report-001", all.get(2).getReportId());

        List<BusinessIdSampleReport> orderReports = store.list(10, "order");
        assertEquals(2, orderReports.size());
        assertEquals("report-003", orderReports.get(0).getReportId());
        assertEquals("report-001", orderReports.get(1).getReportId());
    }

    @Test
    public void shouldReplaceSameReportIdAndIssueDetails() {
        store.record(report("report-001", "order", 100L));
        store.record(report("report-001", "order", 200L));

        List<BusinessIdSampleReport> reports = store.list(10, null);
        assertEquals(1, reports.size());
        assertEquals(200L, reports.get(0).getCheckedAtMillis());
        assertEquals(2, reports.get(0).getIssues().size());
    }

    /** 构造一份带 INFO 与 CRITICAL 差异的完整报告。 */
    private static BusinessIdSampleReport report(String reportId,
                                                  String sceneId,
                                                  long checkedAtMillis) {
        return new BusinessIdSampleReport(reportId, sceneId,
                IdMode.UNIQUE_TREND, "order-db", 2, checkedAtMillis,
                Arrays.asList(
                        new ReconciliationIssue("SAMPLE_INFO",
                                ReconciliationSeverity.INFO,
                                "sample is explainable", "slot=3",
                                "slot=3"),
                        new ReconciliationIssue("BUSINESS_ID_OUT_OF_RANGE",
                                ReconciliationSeverity.CRITICAL,
                                "business id exceeds observed frontier",
                                "sequence < 40", "sequence=200")));
    }
}
