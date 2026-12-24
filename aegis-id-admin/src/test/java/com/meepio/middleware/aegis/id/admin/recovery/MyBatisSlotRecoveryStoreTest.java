package com.meepio.middleware.aegis.id.admin.recovery;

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
 * {@link MyBatisSlotRecoveryStore} 的 H2 集成测试。
 *
 * <p>DB_ONLY 恢复会话是高危操作的事后证据，同时也是跨管理实例的并发锁。
 * 本测试验证持久化层必须满足的五个契约：</p>
 * <ol>
 *   <li>完整会话快照可以落库并读取，包括证据和路由版本；</li>
 *   <li>sessionId 冲突不会覆盖已有证据；</li>
 *   <li>同一槽的 active_scope 唯一，跨进程不能并发创建两个活跃恢复；</li>
 *   <li>状态推进必须带 expectedStatus CAS，终态会释放 active_scope；</li>
 *   <li>列表查询保留 scene / slot / status 过滤和最新优先排序。</li>
 * </ol>
 */
public class MyBatisSlotRecoveryStoreTest {

    /** 每个测试方法重建 H2 schema，避免恢复证据互相污染。 */
    private static final String H2_URL =
            "jdbc:h2:mem:aegis_slot_recovery_store_test;DB_CLOSE_DELAY=-1;"
                    + "NON_KEYWORDS=END,START";

    /** 被测 MyBatis 存储。 */
    private MyBatisSlotRecoveryStore store;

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
        store = new MyBatisSlotRecoveryStore(sessionTemplate,
                transactionTemplate);
    }

    @Test
    public void shouldPersistCompleteSessionEvidence() {
        SlotRecoverySession created = session("session-001", 3, 100L);
        assertTrue(store.insert(created));

        SlotRecoverySession loaded = store.get("session-001");
        assertEquals("order", loaded.getSceneId());
        assertEquals(3, loaded.getSlotId());
        assertEquals(18L, loaded.getExpectedEpoch());
        assertEquals(7L, loaded.getExpectedRouteVersion());
        assertEquals(SlotRecoveryStatus.CREATED, loaded.getStatus());
        assertEquals(1000L, loaded.getDbAuthorizedEnd());
        assertEquals("redis-bucket-new", loaded.getNewRedisBucket());
        assertEquals("operator-001", loaded.getOperator());
        assertEquals("redis repaired", loaded.getReason());
        assertNull(loaded.getRedisReadyEvidence());
        assertNull(loaded.getOldEntryIsolationEvidence());
        assertNull(store.get("missing-session"));
    }

    @Test
    public void shouldRejectDuplicateSessionIdWithoutOverwritingEvidence() {
        SlotRecoverySession first = session("session-002", 3, 100L);
        assertTrue(store.insert(first));

        SlotRecoverySession conflict = new SlotRecoverySession(
                "session-002", "payment", 4, 20L, 8L,
                SlotRecoveryStatus.CREATED, 2000L, "another-bucket",
                null, null, 0L, "operator-002", "conflict", null, 200L, 200L);
        assertFalse(store.insert(conflict));

        SlotRecoverySession loaded = store.get("session-002");
        assertEquals("order", loaded.getSceneId());
        assertEquals(3, loaded.getSlotId());
        assertEquals("redis repaired", loaded.getReason());
    }

    @Test
    public void shouldAllowOnlyOneActiveRecoverySessionPerSlot() {
        SlotRecoverySession first = session("session-003", 3, 100L);
        assertTrue(store.insert(first));

        SlotRecoverySession second = session("session-004", 3, 200L);
        assertFalse(store.insert(second));

        SlotRecoverySession loaded = store.get("session-003");
        assertEquals(SlotRecoveryStatus.CREATED, loaded.getStatus());
    }

    @Test
    public void shouldUseCasAndReleaseActiveScopeAfterTerminalState() {
        SlotRecoverySession created = session("session-005", 3, 100L);
        assertTrue(store.insert(created));

        SlotRecoverySession redisReady = created.withRedisReady(
                "redis-init-ticket-005", 101L);
        assertTrue(store.update("session-005", SlotRecoveryStatus.CREATED,
                redisReady));
        assertFalse(store.update("session-005", SlotRecoveryStatus.CREATED,
                redisReady.withRecovering(102L)));

        SlotRecoverySession isolated = redisReady.withOldEntryIsolated(
                "proxy-close-ticket-005", 102L);
        assertTrue(store.update("session-005",
                SlotRecoveryStatus.REDIS_READY, isolated));
        SlotRecoverySession canceled = isolated.withCanceled(103L);
        assertTrue(store.update("session-005",
                SlotRecoveryStatus.OLD_ENTRY_ISOLATED, canceled));
        assertEquals(SlotRecoveryStatus.CANCELED,
                store.get("session-005").getStatus());

        SlotRecoverySession next = session("session-006", 3, 300L);
        assertTrue(store.insert(next));
        assertEquals(SlotRecoveryStatus.CREATED,
                store.get("session-006").getStatus());
    }

    @Test
    public void shouldListSessionsWithFiltersAndLatestFirstOrder() {
        SlotRecoverySession oldCreated = session("session-a", 3, 100L);
        SlotRecoverySession newCreated = session("session-b", 4, 200L);
        SlotRecoverySession paymentCreated = new SlotRecoverySession(
                "session-c", "payment", 4, 20L, 8L,
                SlotRecoveryStatus.CREATED, 3000L, "payment-bucket",
                null, null, 0L, "operator-002", "payment recovery", null,
                300L, 300L);
        assertTrue(store.insert(oldCreated));
        assertTrue(store.insert(newCreated));
        assertTrue(store.insert(paymentCreated));

        List<SlotRecoverySession> byScene = store.list(new SlotRecoveryQuery(
                10, "order", null, null));
        assertEquals(2, byScene.size());
        assertEquals("session-b", byScene.get(0).getSessionId());
        assertEquals("session-a", byScene.get(1).getSessionId());

        List<SlotRecoverySession> bySlot = store.list(new SlotRecoveryQuery(
                10, "order", Integer.valueOf(4), null));
        assertEquals(1, bySlot.size());
        assertEquals("session-b", bySlot.get(0).getSessionId());

        List<SlotRecoverySession> byStatus = store.list(new SlotRecoveryQuery(
                10, "order", Integer.valueOf(4),
                SlotRecoveryStatus.CREATED));
        assertEquals(1, byStatus.size());
        assertEquals("session-b", byStatus.get(0).getSessionId());
    }

    /** 构造一个 CREATED 会话，时间戳递增便于验证排序。 */
    private static SlotRecoverySession session(String sessionId, int slotId,
                                               long nowMillis) {
        return SlotRecoverySession.created(sessionId, "order", slotId,
                18L, 7L, 1000L, "redis-bucket-new", "operator-001",
                "redis repaired", nowMillis);
    }
}
