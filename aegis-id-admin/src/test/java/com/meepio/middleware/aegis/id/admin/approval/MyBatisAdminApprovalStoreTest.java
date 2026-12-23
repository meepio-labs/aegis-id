package com.meepio.middleware.aegis.id.admin.approval;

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
 * {@link MyBatisAdminApprovalStore} 的 H2 集成测试。
 *
 * <p>该测试验证审批证据在数据库中的四个关键契约：</p>
 * <ol>
 *   <li>PENDING 记录完整落库；</li>
 *   <li>决策使用 expectedStatus CAS，并发重复决策只有一次生效；</li>
 *   <li>消费使用 expectedStatus CAS，APPROVED 只能被消费一次；</li>
 *   <li>列表过滤不丢失请求者、目标场景、槽和状态信息。</li>
 * </ol>
 */
public class MyBatisAdminApprovalStoreTest {

    /** 每个测试方法都重建 schema，避免 H2 内存库中的对象串扰。 */
    private static final String H2_URL =
            "jdbc:h2:mem:aegis_admin_approval_test;DB_CLOSE_DELAY=-1;"
                    + "NON_KEYWORDS=END,START";

    private MyBatisAdminApprovalStore store;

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
        SqlSessionTemplate sessionTemplate = new SqlSessionTemplate(sessionFactory);
        TransactionTemplate transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource));
        store = new MyBatisAdminApprovalStore(sessionTemplate, transactionTemplate);
    }

    @Test
    public void shouldPersistPendingApprovalAndReturnIt() {
        AdminApprovalRecord pending = record("approval-001", "order", 3,
                "requester-001", "slot=3");
        assertTrue(store.insert(pending));

        AdminApprovalRecord loaded = store.get("approval-001");
        assertEquals("PROMOTE_DB_ONLY", loaded.getOperationType());
        assertEquals("order", loaded.getSceneId());
        assertEquals(Integer.valueOf(3), loaded.getSlotId());
        assertEquals("requester-001", loaded.getRequesterId());
        assertEquals(AdminApprovalStatus.PENDING, loaded.getStatus());
        assertEquals("slot=3", loaded.getTargetSnapshot());
        assertEquals(0L, loaded.getDecidedAtMillis());
        assertEquals(0L, loaded.getConsumedAtMillis());
        assertNull(store.get("missing"));
    }

    @Test
    public void shouldUseCasForDecisionAndRejectDuplicateDecision() {
        AdminApprovalRecord pending = record("approval-002", "order", 3,
                "requester-001", "slot=3");
        assertTrue(store.insert(pending));

        AdminApprovalRecord approved = pending.withDecision(
                AdminApprovalStatus.APPROVED, "approver-001",
                "LOCAL_TOKEN", "confirmed", 200L);
        assertTrue(store.decide("approval-002", AdminApprovalStatus.PENDING,
                approved));
        assertFalse(store.decide("approval-002", AdminApprovalStatus.PENDING,
                approved));

        AdminApprovalRecord loaded = store.get("approval-002");
        assertEquals(AdminApprovalStatus.APPROVED, loaded.getStatus());
        assertEquals("approver-001", loaded.getApproverId());
        assertEquals(200L, loaded.getDecidedAtMillis());
    }

    @Test
    public void shouldUseCasForOneTimeConsume() {
        AdminApprovalRecord pending = record("approval-003", "order", 3,
                "requester-001", "slot=3");
        store.insert(pending);
        store.decide("approval-003", AdminApprovalStatus.PENDING,
                pending.withDecision(AdminApprovalStatus.APPROVED,
                        "approver-001", "LOCAL_TOKEN", "confirmed", 200L));

        assertTrue(store.consume("approval-003",
                AdminApprovalStatus.APPROVED, 300L));
        assertFalse(store.consume("approval-003",
                AdminApprovalStatus.APPROVED, 301L));
        assertFalse(store.consume("approval-003",
                AdminApprovalStatus.PENDING, 302L));

        AdminApprovalRecord loaded = store.get("approval-003");
        assertEquals(AdminApprovalStatus.CONSUMED, loaded.getStatus());
        assertEquals(300L, loaded.getConsumedAtMillis());
    }

    @Test
    public void shouldListApprovalsWithFilters() {
        store.insert(record("approval-004", "order", 3,
                "requester-001", "slot=3"));
        store.insert(record("approval-005", "payment", null,
                "requester-002", "scene=payment"));

        List<AdminApprovalRecord> all = store.list(new AdminApprovalQuery(
                10, null, null, null, null, null));
        assertEquals(2, all.size());

        List<AdminApprovalRecord> filtered = store.list(
                new AdminApprovalQuery(10, "payment", null,
                        "CLOSE_SCENE", AdminApprovalStatus.PENDING,
                        "requester-002"));
        assertEquals(1, filtered.size());
        assertEquals("approval-005", filtered.get(0).getApprovalId());
        assertNull(filtered.get(0).getSlotId());
    }

    private static AdminApprovalRecord record(String approvalId,
                                              String sceneId,
                                              Integer slotId,
                                              String requesterId,
                                              String targetSnapshot) {
        String operationType = slotId == null ? "CLOSE_SCENE"
                : "PROMOTE_DB_ONLY";
        return AdminApprovalRecord.pending(approvalId, operationType,
                sceneId, slotId, requesterId, "TEST", "approval test",
                targetSnapshot, 100L);
    }
}
