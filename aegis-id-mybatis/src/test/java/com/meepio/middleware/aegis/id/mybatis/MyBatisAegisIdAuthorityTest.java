package com.meepio.middleware.aegis.id.mybatis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Before;
import org.junit.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * MyBatis DB 权威实现的 H2 集成测试。
 *
 * <p>重点覆盖冻结契约、幂等授权、边界顺序推进和观测记录幂等。
 * 这些测试不是并发压测，而是验证 SQL 条件与事务语义没有偏离协议。</p>
 */
public class MyBatisAegisIdAuthorityTest {
    private MyBatisAegisIdAuthority authority;

    @Before
    public void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:aegis_id_mybatis_test;"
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
        TransactionTemplate transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource));
        authority = new MyBatisAegisIdAuthority(sessionTemplate, transactionTemplate);
    }

    @Test
    public void shouldCreateSceneAndSlot() {
        Scene scene = authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        SlotState slot = authority.createSlot("order", 3, 1L, 1L, "owner");

        assertEquals(0L, scene.getInitialLocalSeq());
        assertEquals(0L, slot.getAuthorizedEnd());
        assertEquals(SlotRuntimeState.NORMAL, slot.getRuntimeState());
    }

    @Test
    public void shouldListScenesWithFiltersAndPagination() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        authority.createScene("payment", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "payment-app");

        List<Scene> all = authority.listScenes(new SceneQuery(
                10, 0, IdMode.UNIQUE_TREND, SceneStatus.ACTIVE, null));
        List<Scene> secondPage = authority.listScenes(new SceneQuery(
                1, 1, null, SceneStatus.ACTIVE, null));
        List<Scene> ownerFiltered = authority.listScenes(new SceneQuery(
                10, 0, null, null, "payment-app"));

        assertEquals(2, all.size());
        assertEquals("order", all.get(0).getSceneId());
        assertEquals("payment", all.get(1).getSceneId());
        assertEquals(1, secondPage.size());
        assertEquals("payment", secondPage.get(0).getSceneId());
        assertEquals(1, ownerFiltered.size());
        assertEquals("payment", ownerFiltered.get(0).getSceneId());
    }

    @Test
    public void shouldListSlotsInSlotIdOrderAndRejectUnknownScene() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 5, 1L, 1L, "owner-5");
        authority.createSlot("order", 1, 1L, 1L, "owner-1");

        List<SlotState> slots = authority.listSlots("order");

        assertEquals(2, slots.size());
        assertEquals(1, slots.get(0).getSlotId());
        assertEquals(5, slots.get(1).getSlotId());

        try {
            authority.listSlots("missing");
            fail("unknown scene must not be treated as an empty slot list");
        } catch (AegisIdException expected) {
            // 未知场景必须保持 404 语义，不能与空槽列表混淆。
        }
    }

    @Test
    public void shouldAuthorizeAndReplaySameRangeId() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");

        RangeGrant first = authority.authorize("order", 3, "R-001", 1000L,
                "owner", "fp-001");
        RangeGrant replay = authority.authorize("order", 3, "R-001", 1000L,
                "owner", "fp-001");
        SlotState slot = authority.getSlotState("order", 3);

        assertEquals(0L, first.getStart());
        assertEquals(1000L, first.getEnd());
        assertEquals(first.getRangeId(), replay.getRangeId());
        assertEquals(first.getStart(), replay.getStart());
        assertEquals(first.getEnd(), replay.getEnd());
        assertEquals(1000L, slot.getAuthorizedEnd());
    }

    @Test
    public void shouldAuthorizeSequentialRangesFromAuthorizedEnd() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");

        RangeGrant second = authority.authorize("order", 3, "R-002", 500L,
                "owner", "fp-002");

        assertEquals(1000L, second.getStart());
        assertEquals(1500L, second.getEnd());
        assertEquals(1500L, authority.getSlotState("order", 3).getAuthorizedEnd());
    }

    @Test
    public void shouldRejectRangeIdReplayWithDifferentFingerprint() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");

        try {
            authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-002");
            fail("rangeId replay with another fingerprint should be rejected");
        } catch (AegisIdException expected) {
            // 幂等键被复用但请求身份不同，必须显式拒绝。
        }
    }

    @Test
    public void shouldRejectRangeIdReplayWithDifferentSize() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");

        try {
            authority.authorize("order", 3, "R-001", 2000L, "owner", "fp-001");
            fail("rangeId replay with another size should be rejected");
        } catch (AegisIdException expected) {
            // 同一 rangeId 表示同一逻辑授权，大小变化必须视为冲突。
            assertEquals(1000L, authority.getSlotState("order", 3).getAuthorizedEnd());
        }
    }

    @Test
    public void shouldRecordAllocationObservationIdempotently() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = authority.authorize("order", 3, "R-001", 1000L,
                "owner", "fp-001");
        AllocObservation observation = new AllocObservation("A-001", "order", 3,
                grant.getEpoch(), grant.getRangeId(), 100L, 200L, "jvm-1",
                "A-001:jvm-1", AllocStatus.OBSERVED);

        authority.recordAllocation(observation);
        authority.recordAllocation(observation);

        AllocObservation saved = authority.getAllocObservation("A-001");
        assertEquals(100L, saved.getStart());
        assertEquals(200L, saved.getEnd());
        assertEquals(AllocStatus.OBSERVED, saved.getStatus());
    }

    @Test
    public void shouldTransitionRangeStatus() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");

        assertEquals(RangeGrantStatus.INSTALLED,
                authority.markRangeInstalled("R-001").getStatus());
        assertEquals(RangeGrantStatus.CONSUMING,
                authority.markRangeConsuming("R-001").getStatus());
    }

    @Test
    public void shouldFreezeSlotAndRejectAuthorization() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.freezeSlot("order", 3);

        try {
            authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
            fail("frozen slot should reject authorization");
        } catch (AegisIdException expected) {
            // 冻结期间不允许扩大权威边界。
        }
    }

    @Test
    public void shouldPromoteEpochToDbOnlyAndAbandonOldEpochRanges() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
        authority.markRangeInstalled("R-001");
        authority.freezeSlot("order", 3);

        SlotState promoted = authority.promoteEpochToDbOnly("order", 3,
                1L, 1800L, "operator", "redis rollback");

        assertEquals(2L, promoted.getEpoch());
        assertEquals(2L, promoted.getRouteVersion());
        assertEquals(1800L, promoted.getAuthorizedEnd());
        assertEquals(SlotRuntimeState.DB_ONLY, promoted.getRuntimeState());
        assertEquals(RangeGrantStatus.ABANDONED,
                authority.getRangeGrant("R-001").getStatus());

        RangeGrant next = authority.authorize("order", 3, "R-002", 100L,
                "owner", "fp-002");
        assertEquals(2L, next.getEpoch());
        assertEquals(1800L, next.getStart());
        assertEquals(1900L, next.getEnd());

        try {
            authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
            fail("old epoch range replay should be rejected");
        } catch (AegisIdException expected) {
            // 旧代授权已废弃，重放不能把它恢复成新代可用区间。
        }
    }

    @Test
    public void shouldRejectInvalidEpochPromotion() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
        authority.freezeSlot("order", 3);

        try {
            authority.promoteEpochToDbOnly("order", 3, 2L, 1000L,
                    "operator", "wrong expected epoch");
            fail("stale expected epoch should be rejected");
        } catch (AegisIdException expected) {
            // expectedEpoch 是 CAS 条件，不匹配时禁止推进权威状态。
        }
        try {
            authority.promoteEpochToDbOnly("order", 3, 1L, 999L,
                    "operator", "unsafe rollback");
            fail("safe end less than authorized end should be rejected");
        } catch (AegisIdException expected) {
            // 安全前沿只能向前，禁止把已授权边界回退后再重叠发放。
        }

        SlotState slot = authority.promoteEpochToDbOnly("order", 3,
                1L, 1500L, "operator", "valid promotion");
        assertEquals(2L, slot.getEpoch());
        assertEquals(1500L, slot.getAuthorizedEnd());
    }

    @Test
    public void shouldRecoverDbOnlyWithoutReusingDbOnlyRanges() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.authorize("order", 3, "R-001", 1000L, "owner", "fp-001");
        authority.freezeSlot("order", 3);
        authority.promoteEpochToDbOnly("order", 3, 1L, 1000L,
                "operator", "redis rollback");

        // 模拟 DB_ONLY 兜底期间领取的小批：range 是 CONSUMING。
        authority.authorize("order", 3, "DBONLY-R-002", 100L,
                "owner", "fp-002");
        authority.markRangeConsuming("DBONLY-R-002");

        SlotState recovered = authority.resumeSlotFromDbOnly(
                "order", 3, 2L, 2L, "aegis:order:3:v2",
                "operator", "redis rebuilt");

        assertEquals(2L, recovered.getEpoch());
        assertEquals(3L, recovered.getRouteVersion());
        assertEquals(1100L, recovered.getAuthorizedEnd());
        assertEquals(SlotRuntimeState.NORMAL, recovered.getRuntimeState());
        assertEquals(RangeGrantStatus.ABANDONED,
                authority.getRangeGrant("DBONLY-R-002").getStatus());

        RangeGrant next = authority.authorize("order", 3, "R-003", 100L,
                "owner", "fp-003");
        assertEquals(2L, next.getEpoch());
        assertEquals(1100L, next.getStart());
        assertEquals(1200L, next.getEnd());
    }

    @Test
    public void shouldRejectStaleDbOnlyRecoveryIdentity() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        authority.freezeSlot("order", 3);
        authority.promoteEpochToDbOnly("order", 3, 1L, 1000L,
                "operator", "redis rollback");

        try {
            authority.resumeSlotFromDbOnly("order", 3, 2L, 1L,
                    "aegis:order:3:v2", "operator", "stale route");
            fail("stale routeVersion should be rejected");
        } catch (AegisIdException expected) {
            // routeVersion 是恢复 CAS 的组成部分，旧请求不能重复恢复。
        }
    }

    @Test
    public void shouldListGrantsAndObservations() {
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        authority.createSlot("order", 3, 1L, 1L, "owner");
        RangeGrant grant = authority.authorize("order", 3, "R-001", 1000L,
                "owner", "fp-001");
        authority.recordAllocation(new AllocObservation("A-001", "order", 3,
                grant.getEpoch(), grant.getRangeId(), 0L, 100L, "jvm-1",
                "A-001:jvm-1", AllocStatus.OBSERVED));

        List<RangeGrant> grants = authority.listRangeGrants("order");
        List<AllocObservation> observations = authority.listAllocObservations("order");

        assertEquals(1, grants.size());
        assertEquals(1, observations.size());
    }
}
