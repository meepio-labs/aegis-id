package com.meepio.middleware.aegis.id.admin.incident;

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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 管理事件 MyBatis 存储的 H2 集成测试。
 *
 * <p>验证 SQL 层必须维持与内存实现一致的安全契约：来源指纹唯一、状态 CAS、
 * 工单结果可回写、事件按创建时间倒序查询。</p>
 */
public class MyBatisAdminIncidentStoreTest {

    /** 每个测试方法独立 H2 数据库，避免历史事件污染断言。 */
    private static final String H2_URL = "jdbc:h2:mem:aegis_admin_incident_test;"
            + "DB_CLOSE_DELAY=-1;NON_KEYWORDS=END,START";

    private JdbcDataSource dataSource;
    private MyBatisAdminIncidentStore store;

    @Before
    public void setUp() throws Exception {
        dataSource = new JdbcDataSource();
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
        SqlSessionTemplate sessionTemplate = new SqlSessionTemplate(sessionFactory);
        TransactionTemplate transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource));
        store = new MyBatisAdminIncidentStore(sessionTemplate, transactionTemplate);
    }

    @Test
    public void shouldPersistIncidentAndRejectDuplicateFingerprint() {
        AdminIncidentRecord record = record("event-001", "fingerprint-001", 100L);
        assertTrue(store.insert(record));
        assertFalse(store.insert(record("event-002", "fingerprint-001", 101L)));

        AdminIncidentRecord loaded = store.get("event-001");
        assertEquals("RECONCILIATION", loaded.getSourceType());
        assertEquals("order", loaded.getSceneId());
        assertEquals(3, loaded.getSlotId());
        assertEquals(AdminIncidentSeverity.P0, loaded.getSeverity());
        assertEquals(Arrays.asList("REDIS_EPOCH_ROLLBACK", "DB_RANGE_OVERLAP"),
                loaded.getCriticalCodes());
        assertEquals(AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                loaded.getRecommendedApprovalType());
        assertNull(store.get("missing"));
    }

    @Test
    public void shouldQueryBySourceFingerprint() {
        AdminIncidentRecord record = record("event-001", "fingerprint-001", 100L);
        store.insert(record);

        AdminIncidentRecord loaded = store.getBySourceFingerprint(
                "fingerprint-001");
        assertEquals(record.getEventId(), loaded.getEventId());
        assertEquals(record.getSourceFingerprint(), loaded.getSourceFingerprint());
        assertEquals(record.getSceneId(), loaded.getSceneId());
        assertEquals(record.getSlotId(), loaded.getSlotId());
        assertNull(store.getBySourceFingerprint("missing"));
    }

    @Test
    public void shouldUpdateStatusWithExpectedStatusCas() {
        store.insert(record("event-001", "fingerprint-001", 100L));

        assertTrue(store.updateStatus("event-001", AdminIncidentStatus.OPEN,
                AdminIncidentStatus.PROCESSING, 200L));
        assertFalse(store.updateStatus("event-001", AdminIncidentStatus.OPEN,
                AdminIncidentStatus.CLOSED, 300L));
        assertTrue(store.updateStatus("event-001", AdminIncidentStatus.PROCESSING,
                AdminIncidentStatus.CLOSED, 400L));

        assertEquals(AdminIncidentStatus.CLOSED, store.get("event-001").getStatus());
        assertEquals(400L, store.get("event-001").getUpdatedAtMillis());
    }

    @Test
    public void shouldAttachTicketResult() {
        store.insert(record("event-001", "fingerprint-001", 100L));

        assertTrue(store.attachTicket("event-001", "OPS-001",
                "https://ops/1", AdminIncidentTicketStatus.LINKED,
                null, 200L));

        AdminIncidentRecord loaded = store.get("event-001");
        assertEquals("OPS-001", loaded.getTicketId());
        assertEquals("https://ops/1", loaded.getTicketUrl());
        assertEquals(AdminIncidentTicketStatus.LINKED, loaded.getTicketStatus());
        assertNull(loaded.getTicketError());

        assertTrue(store.attachTicket("event-001", null, null,
                AdminIncidentTicketStatus.FAILED, "external timeout", 300L));
        AdminIncidentRecord failed = store.get("event-001");
        assertNull(failed.getTicketId());
        assertEquals(AdminIncidentTicketStatus.FAILED, failed.getTicketStatus());
        assertEquals("external timeout", failed.getTicketError());
    }

    @Test
    public void shouldListNewestFirstWithFilters() {
        store.insert(record("event-old", "fingerprint-old", 100L));
        store.insert(record("event-new", "fingerprint-new", 200L));

        List<AdminIncidentRecord> all = store.list(new AdminIncidentQuery(
                10, "order", 3, AdminIncidentStatus.OPEN,
                AdminIncidentSeverity.P0));
        assertEquals("event-new", all.get(0).getEventId());
        assertEquals("event-old", all.get(1).getEventId());

        List<AdminIncidentRecord> filtered = store.list(new AdminIncidentQuery(
                10, "payment", null, null, null));
        assertEquals(0, filtered.size());
    }

    private static AdminIncidentRecord record(String eventId,
                                              String fingerprint,
                                              long timestamp) {
        return new AdminIncidentRecord(
                eventId,
                AdminIncidentService.SOURCE_RECONCILIATION,
                fingerprint,
                "order",
                3,
                AdminIncidentSeverity.P0,
                Arrays.asList("REDIS_EPOCH_ROLLBACK", "DB_RANGE_OVERLAP"),
                AdminIncidentStatus.OPEN,
                "CRITICAL reconciliation on order/3",
                "critical summary",
                AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                "DB authority invariant is broken",
                null,
                null,
                AdminIncidentTicketStatus.NONE,
                null,
                timestamp,
                timestamp);
    }
}
