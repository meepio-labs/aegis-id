package com.meepio.middleware.aegis.id.admin.failover;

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
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@link MyBatisSlotFailoverStore} 的 H2 集成测试。
 *
 * <p>故障切换会话是事故证据，不是普通展示数据。该测试验证 DB 存储必须
 * 满足的四个契约：</p>
 * <ol>
 *   <li>完整快照能落库并读取，包括 nullable 前沿证据；</li>
 *   <li>sessionId 唯一冲突不会覆盖已有会话；</li>
 *   <li>状态推进必须带 expectedStatus CAS，并发操作只有一次生效；</li>
 *   <li>列表查询必须保留场景、槽、状态过滤和最新优先排序。</li>
 * </ol>
 */
public class MyBatisSlotFailoverStoreTest {

    /** 每个测试方法重建 H2 schema，避免不同测试的会话证据互相污染。 */
    private static final String H2_URL =
            "jdbc:h2:mem:aegis_slot_failover_test;DB_CLOSE_DELAY=-1;"
                    + "NON_KEYWORDS=END,START";

    /** 被测 MyBatis 存储。 */
    private MyBatisSlotFailoverStore store;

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
        store = new MyBatisSlotFailoverStore(sessionTemplate,
                transactionTemplate);
    }

    @Test
    public void shouldPersistFrozenSessionAndReadCompleteEvidence() {
        SlotFailoverSession session = frozen("session-001", "order", 3,
                18L, 1000L, "operator-001", "redis rollback", 100L);
        assertTrue(store.insert(session));

        SlotFailoverSession loaded = store.get("session-001");
        assertEquals("order", loaded.getSceneId());
        assertEquals(3, loaded.getSlotId());
        assertEquals(18L, loaded.getExpectedEpoch());
        assertEquals(SlotFailoverStatus.FROZEN, loaded.getStatus());
        assertEquals(1000L, loaded.getDbAuthorizedEnd());
        assertEquals(1000L, loaded.getSafeAuthorizedEnd());
        assertEquals("operator-001", loaded.getOperator());
        assertEquals("redis rollback", loaded.getReason());
        assertEquals(100L, loaded.getCreatedAtMillis());
        assertNull(loaded.getIsolationEvidence());
        assertNull(loaded.getIsolatedFrontier());
        assertNull(loaded.getOperatorSafeEnd());
        assertNull(store.get("missing"));
    }

    @Test
    public void shouldRejectDuplicateSessionIdWithoutOverwritingEvidence() {
        SlotFailoverSession first = frozen("session-002", "order", 3,
                18L, 1000L, "operator-001", "redis rollback", 100L);
        assertTrue(store.insert(first));

        SlotFailoverSession conflict = frozen("session-002", "payment", 4,
                20L, 2000L, "operator-002", "conflict", 200L);
        assertFalse(store.insert(conflict));

        SlotFailoverSession loaded = store.get("session-002");
        assertEquals("order", loaded.getSceneId());
        assertEquals(3, loaded.getSlotId());
        assertEquals(18L, loaded.getExpectedEpoch());
        assertEquals("redis rollback", loaded.getReason());
    }

    @Test
    public void shouldUseCasForStateTransitionAndRejectStaleTransition() {
        SlotFailoverSession session = frozen("session-003", "order", 3,
                18L, 1000L, "operator-001", "redis rollback", 100L);
        store.insert(session);

        SlotFailoverSession isolated = session.withIsolation(
                "proxy-ticket-001", 1100L, 200L);
        assertTrue(store.update("session-003",
                SlotFailoverStatus.FROZEN, isolated));

        // 第二次使用旧 expectedStatus 模拟并发管理实例，必须失败。
        assertFalse(store.update("session-003",
                SlotFailoverStatus.FROZEN, isolated));

        SlotFailoverSession loaded = store.get("session-003");
        assertEquals(SlotFailoverStatus.ISOLATED, loaded.getStatus());
        assertEquals("proxy-ticket-001", loaded.getIsolationEvidence());
        assertEquals(Long.valueOf(1100L), loaded.getIsolatedFrontier());
        assertEquals(1100L, loaded.getSafeAuthorizedEnd());
        assertEquals(200L, loaded.getUpdatedAtMillis());
    }

    @Test
    public void shouldListSessionsWithFiltersAndLatestFirstOrder() {
        SlotFailoverSession first = frozen("session-004", "order", 3,
                18L, 1000L, "operator-001", "redis rollback", 100L);
        SlotFailoverSession second = frozen("session-005", "order", 4,
                18L, 2000L, "operator-002", "redis rollback", 200L);
        SlotFailoverSession third = frozen("session-006", "payment", 1,
                20L, 3000L, "operator-003", "manual review", 300L);
        assertTrue(store.insert(first));
        assertTrue(store.insert(second));
        assertTrue(store.insert(third));

        List<SlotFailoverSession> all = store.list(
                new SlotFailoverQuery(10, null, null, null));
        assertEquals(3, all.size());
        assertEquals("session-006", all.get(0).getSessionId());
        assertEquals("session-005", all.get(1).getSessionId());
        assertEquals("session-004", all.get(2).getSessionId());

        List<SlotFailoverSession> sceneAndSlot = store.list(
                new SlotFailoverQuery(10, "order", 4, null));
        assertEquals(1, sceneAndSlot.size());
        assertEquals("session-005", sceneAndSlot.get(0).getSessionId());

        List<SlotFailoverSession> status = store.list(
                new SlotFailoverQuery(10, "order", null,
                        SlotFailoverStatus.FROZEN));
        assertEquals(2, status.size());
    }

    /** 构造 FROZEN 初始会话，字段含义与生产编排服务保持一致。 */
    private static SlotFailoverSession frozen(String sessionId, String sceneId,
                                              int slotId, long epoch,
                                              long authorizedEnd,
                                              String operator, String reason,
                                              long nowMillis) {
        return SlotFailoverSession.frozen(sessionId, sceneId, slotId, epoch,
                authorizedEnd, operator, reason, nowMillis);
    }
}
