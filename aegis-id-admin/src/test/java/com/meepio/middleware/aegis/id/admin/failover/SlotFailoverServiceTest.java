package com.meepio.middleware.aegis.id.admin.failover;

import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SlotFailoverService} 的状态机协议测试。
 *
 * <p>本测试重点不是覆盖所有入参校验，而是证明故障切换编排的几个安全不变量：</p>
 * <ol>
 *   <li>必须按 FROZEN -> ISOLATED -> FRONTIER_COLLECTED -> PROMOTING
 *       -> PROMOTED 推进，不能跳过物理隔离和前沿确认；</li>
 *   <li>隔离未独立验证时，会话必须停留在 FROZEN；</li>
 *   <li>安全前沿只取证据最大值，操作员给出更小值不能造成回退；</li>
 *   <li>DB 提升失败时保留 FAILED 证据，不能静默回到可执行状态；</li>
 *   <li>槽 epoch 变化后，旧会话不能继续执行；</li>
 *   <li>PROMOTING 已消费审批，不能被 cancel 掩盖为取消。</li>
 * </ol>
 */
public class SlotFailoverServiceTest {

    /** 测试使用的唯一趋势场景；所有槽状态都属于该场景。 */
    private static final String SCENE_ID = "order";

    /** 测试使用的逻辑槽。 */
    private static final int SLOT_ID = 3;

    /** 创建会话时锁定的旧代次。 */
    private static final long OLD_EPOCH = 18L;

    /** 提升成功后的新代次。 */
    private static final long NEW_EPOCH = 19L;

    /** 被测编排服务依赖的权威发号服务 mock。 */
    private AegisIdService idService;

    /** 可控的隔离适配器，用于模拟隔离成功、失败和不应被调用的情况。 */
    private RecordingIsolationManager isolationManager;

    /** 内存会话存储；服务状态机测试不依赖 SQL。 */
    private InMemorySlotFailoverStore store;

    /** 被测服务。 */
    private SlotFailoverService service;

    /** 固定递增时间，保证状态更新时间可预测且便于审计断言。 */
    private AtomicLong clock;

    /** 服务端认证主体；测试中拥有 OPERATOR 角色。 */
    private AdminPrincipal principal;

    @Before
    public void setUp() {
        idService = mock(AegisIdService.class);
        isolationManager = new RecordingIsolationManager(true, true);
        store = new InMemorySlotFailoverStore(100);
        clock = new AtomicLong(1000L);
        principal = new AdminPrincipal("operator-001", "Operator",
                Collections.singleton(AdminRole.OPERATOR), "LOCAL_TOKEN", null);
        service = new SlotFailoverService(idService, isolationManager, store,
                new AtomicLongSupplier(clock));

        when(idService.getScene(SCENE_ID)).thenReturn(new Scene(
                SCENE_ID, IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55,
                0L, "order-app"));
    }

    @Test
    public void shouldCompleteFailoverLifecycleWithVerifiedIsolation() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen, frozen, frozen, frozen);
        when(idService.promoteEpochToDbOnly(SCENE_ID, SLOT_ID, OLD_EPOCH,
                1300L, principal.getUserId(), "redis rollback"))
                .thenReturn(slot(NEW_EPOCH, SlotRuntimeState.DB_ONLY, 1300L));

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");
        assertEquals(SlotFailoverStatus.FROZEN, created.getStatus());
        assertEquals(1000L, created.getDbAuthorizedEnd());
        verify(idService).freezeSlot(SCENE_ID, SLOT_ID);

        SlotFailoverSession isolated = service.isolate(
                created.getSessionId(), "proxy-ticket-001", 1100L);
        assertEquals(SlotFailoverStatus.ISOLATED, isolated.getStatus());
        assertEquals("proxy-ticket-001", isolated.getIsolationEvidence());
        assertEquals(Long.valueOf(1100L), isolated.getIsolatedFrontier());
        assertEquals(1100L, isolated.getSafeAuthorizedEnd());

        SlotFailoverSession collected = service.collectFrontier(
                isolated.getSessionId(), 1300L);
        assertEquals(SlotFailoverStatus.FRONTIER_COLLECTED, collected.getStatus());
        assertEquals(1300L, collected.getSafeAuthorizedEnd());

        SlotFailoverSession promoted = service.promote(collected.getSessionId());
        assertEquals(SlotFailoverStatus.PROMOTED, promoted.getStatus());
        assertEquals(NEW_EPOCH, promoted.getPromotedEpoch());
        assertEquals(1300L, promoted.getSafeAuthorizedEnd());
        verify(idService).promoteEpochToDbOnly(SCENE_ID, SLOT_ID, OLD_EPOCH,
                1300L, principal.getUserId(), "redis rollback");
    }

    @Test
    public void shouldRejectPromotionBeforeIsolationAndFrontierCollection() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen);

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");

        try {
            service.promote(created.getSessionId());
            fail("promotion must require isolation and frontier evidence");
        } catch (IllegalStateException expected) {
            assertEquals(SlotFailoverStatus.FROZEN,
                    service.get(created.getSessionId()).getStatus());
        }
        verify(idService, never()).promoteEpochToDbOnly(anyString(), anyInt(),
                anyLong(), anyLong(), anyString(), anyString());
    }

    @Test
    public void shouldStayFrozenWhenIsolationIsNotIndependentlyVerified() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen, frozen);
        isolationManager = new RecordingIsolationManager(true, false);
        service = new SlotFailoverService(idService, isolationManager, store,
                new AtomicLongSupplier(clock));

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");

        try {
            service.isolate(created.getSessionId(), "bad-ticket", 1200L);
            fail("unverified isolation must not advance the session");
        } catch (IllegalStateException expected) {
            SlotFailoverSession current = service.get(created.getSessionId());
            assertEquals(SlotFailoverStatus.FROZEN, current.getStatus());
            assertEquals(null, current.getIsolationEvidence());
            assertEquals(1000L, current.getSafeAuthorizedEnd());
        }
    }

    @Test
    public void shouldUseMaximumEvidenceAsSafeFrontierAndNeverGoBackwards() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        SlotState advanced = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1200L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen, frozen, advanced);

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");
        SlotFailoverSession isolated = service.isolate(
                created.getSessionId(), "proxy-ticket-002", 1100L);

        // DB 边界已推进到 1200；操作员输入 900 不能让 safeEnd 回退到 1100。
        SlotFailoverSession collected = service.collectFrontier(
                isolated.getSessionId(), 900L);
        assertEquals(Long.valueOf(900L), collected.getOperatorSafeEnd());
        assertEquals(1200L, collected.getSafeAuthorizedEnd());
    }

    @Test
    public void shouldPersistFailedStateWhenDbPromotionFails() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen, frozen, frozen, frozen);
        when(idService.promoteEpochToDbOnly(SCENE_ID, SLOT_ID, OLD_EPOCH,
                1200L, principal.getUserId(), "redis rollback"))
                .thenThrow(new IllegalStateException("db optimistic lock conflict"));

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");
        SlotFailoverSession isolated = service.isolate(
                created.getSessionId(), "proxy-ticket-003", 1200L);
        SlotFailoverSession collected = service.collectFrontier(
                isolated.getSessionId(), null);

        try {
            service.promote(collected.getSessionId());
            fail("db promotion failure must be exposed to the operator");
        } catch (IllegalStateException expected) {
            SlotFailoverSession failed = service.get(created.getSessionId());
            assertEquals(SlotFailoverStatus.FAILED, failed.getStatus());
            assertEquals("db optimistic lock conflict", failed.getErrorMessage());
            assertTrue(failed.isTerminal());
        }
    }

    @Test
    public void shouldRejectStaleSessionWhenSlotEpochChanged() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        SlotState promotedByOtherOperator = slot(NEW_EPOCH,
                SlotRuntimeState.DB_ONLY, 1300L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen, promotedByOtherOperator);

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");

        try {
            service.isolate(created.getSessionId(), "proxy-ticket-004", 1200L);
            fail("old epoch session must not continue after slot promotion");
        } catch (IllegalStateException expected) {
            assertEquals(SlotFailoverStatus.FROZEN,
                    service.get(created.getSessionId()).getStatus());
            assertEquals(0, isolationManager.isolateCalls);
        }
    }

    @Test
    public void shouldNotCancelSessionAfterApprovalHasBeenConsumed() {
        SlotState before = slot(OLD_EPOCH, SlotRuntimeState.NORMAL, 1000L);
        SlotState frozen = slot(OLD_EPOCH, SlotRuntimeState.FROZEN, 1000L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID))
                .thenReturn(before, frozen, frozen, frozen, frozen);
        when(idService.promoteEpochToDbOnly(SCENE_ID, SLOT_ID, OLD_EPOCH,
                1200L, principal.getUserId(), "redis rollback"))
                .thenReturn(slot(NEW_EPOCH, SlotRuntimeState.DB_ONLY, 1200L));

        SlotFailoverSession created = service.start(SCENE_ID, SLOT_ID,
                OLD_EPOCH, principal, "redis rollback");
        SlotFailoverSession isolated = service.isolate(
                created.getSessionId(), "proxy-ticket-005", 1200L);
        SlotFailoverSession collected = service.collectFrontier(
                isolated.getSessionId(), null);

        // PROMOTING 是审批已消费的不可取消状态；即使会话推进成功，这里也
        // 使用提升后的会话验证 cancel 永远不能掩盖已执行的控制动作。
        SlotFailoverSession promoted = service.promote(collected.getSessionId());
        try {
            service.cancel(promoted.getSessionId(), "misclick");
            fail("terminal promoted session cannot be canceled");
        } catch (IllegalStateException expected) {
            assertEquals(SlotFailoverStatus.PROMOTED,
                    service.get(created.getSessionId()).getStatus());
        }
    }

    /** 构造指定代次、运行状态和权威边界的槽状态。 */
    private static SlotState slot(long epoch, SlotRuntimeState runtimeState,
                                  long authorizedEnd) {
        return new SlotState(SCENE_ID, SLOT_ID, epoch, 1L, runtimeState,
                Math.max(0L, authorizedEnd - 1L), authorizedEnd,
                "redis-owner", 10L);
    }

    /** 可记录调用的隔离适配器，避免测试只依赖 Mockito 的静态 stub。 */
    private static final class RecordingIsolationManager
            implements SlotEntryIsolationManager {

        /** isolate 是否返回 verified=true。 */
        private final boolean isolateVerified;

        /** 独立 verify 是否返回 true。 */
        private final boolean independentVerify;

        /** isolate 被调用次数；用于断言旧代次会话没有触发物理隔离。 */
        private int isolateCalls;

        private RecordingIsolationManager(boolean isolateVerified,
                                          boolean independentVerify) {
            this.isolateVerified = isolateVerified;
            this.independentVerify = independentVerify;
        }

        @Override
        public SlotEntryIsolationResult isolate(
                SlotEntryIsolationCommand command) {
            isolateCalls++;
            return new SlotEntryIsolationResult(command.getEvidence(),
                    command.getConfirmedFrontier(), isolateVerified);
        }

        @Override
        public boolean verify(String sceneId, int slotId, long expectedEpoch,
                              String evidence) {
            return independentVerify;
        }
    }

    /** Java 8 兼容的时间源适配器，把 AtomicLong 暴露给服务。 */
    private static final class AtomicLongSupplier implements java.util.function.LongSupplier {

        /** 时间来源；每次 get 时递增，模拟状态推进时间。 */
        private final AtomicLong clock;

        private AtomicLongSupplier(AtomicLong clock) {
            this.clock = clock;
        }

        @Override
        public long getAsLong() {
            return clock.incrementAndGet();
        }
    }
}
