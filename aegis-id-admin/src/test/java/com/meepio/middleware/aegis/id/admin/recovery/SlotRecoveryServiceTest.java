package com.meepio.middleware.aegis.id.admin.recovery;

import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationCommand;
import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationResult;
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
 * {@link SlotRecoveryService} 的恢复协议测试。
 *
 * <p>测试重点不是入参覆盖，而是恢复编排的安全不变量：</p>
 * <ol>
 *   <li>必须按 CREATED -> REDIS_READY -> OLD_ENTRY_ISOLATED ->
 *       RECOVERING -> RECOVERED 推进；</li>
 *   <li>新 bucket 未验证、验证到不同 bucket 或旧入口未隔离时不能恢复；</li>
 *   <li>会话身份过期后不能继续执行高危动作；</li>
 *   <li>恢复不提升 epoch、不修改 authorizedEnd，只推进 routeVersion；</li>
 *   <li>权威恢复失败时保留 FAILED 证据，不能自动重试；</li>
 *   <li>RECOVERING 已消费审批，不能被 cancel 掩盖。</li>
 * </ol>
 */
public class SlotRecoveryServiceTest {

    /** 测试使用的唯一趋势场景。 */
    private static final String SCENE_ID = "order";

    /** 测试使用的逻辑槽。 */
    private static final int SLOT_ID = 3;

    /** DB_ONLY 槽当前代次。 */
    private static final long EPOCH = 18L;

    /** DB_ONLY 槽当前路由版本。 */
    private static final long ROUTE_VERSION = 7L;

    /** 声明的新 Redis bucket。 */
    private static final String NEW_BUCKET = "redis-bucket-new";

    /** 权威发号服务 mock。 */
    private AegisIdService idService;

    /** 可控的新 Redis 就绪适配器。 */
    private RecordingReadinessManager readinessManager;

    /** 可控的旧入口隔离适配器。 */
    private RecordingIsolationManager isolationManager;

    /** 内存恢复会话存储。 */
    private InMemorySlotRecoveryStore store;

    /** 被测服务。 */
    private SlotRecoveryService service;

    /** 固定递增时间源。 */
    private AtomicLong clock;

    /** 服务端认证主体。 */
    private AdminPrincipal principal;

    @Before
    public void setUp() {
        idService = mock(AegisIdService.class);
        readinessManager = new RecordingReadinessManager(true, NEW_BUCKET);
        isolationManager = new RecordingIsolationManager(true, true);
        store = new InMemorySlotRecoveryStore(100);
        clock = new AtomicLong(1000L);
        principal = new AdminPrincipal("operator-001", "Operator",
                Collections.singleton(AdminRole.OPERATOR), "LOCAL_TOKEN", null);
        service = new SlotRecoveryService(idService, readinessManager,
                isolationManager, store, new AtomicLongSupplier(clock));

        when(idService.getScene(SCENE_ID)).thenReturn(new Scene(
                SCENE_ID, IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55,
                0L, "order-app"));
    }

    @Test
    public void shouldCompleteRecoveryWithVerifiedEvidence() {
        SlotState dbOnly = slot(EPOCH, ROUTE_VERSION,
                SlotRuntimeState.DB_ONLY, 1000L);
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(dbOnly);
        SlotState recovered = slot(EPOCH, ROUTE_VERSION + 1L,
                SlotRuntimeState.NORMAL, 1000L);
        when(idService.resumeSlotFromDbOnly(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, "operator-001",
                "redis repaired")).thenReturn(recovered);

        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");
        assertEquals(SlotRecoveryStatus.CREATED, created.getStatus());
        assertEquals(1000L, created.getDbAuthorizedEnd());
        verify(idService, never()).freezeSlot(anyString(), anyInt());

        SlotRecoverySession redisReady = service.verifyRedis(
                created.getSessionId(), "redis-init-ticket-001");
        assertEquals(SlotRecoveryStatus.REDIS_READY, redisReady.getStatus());
        assertEquals("redis-init-ticket-001",
                redisReady.getRedisReadyEvidence());

        SlotRecoverySession isolated = service.isolateOldEntry(
                redisReady.getSessionId(), "proxy-close-ticket-001");
        assertEquals(SlotRecoveryStatus.OLD_ENTRY_ISOLATED,
                isolated.getStatus());
        assertEquals("proxy-close-ticket-001",
                isolated.getOldEntryIsolationEvidence());

        SlotRecoverySession result = service.recover(isolated.getSessionId());
        assertEquals(SlotRecoveryStatus.RECOVERED, result.getStatus());
        assertEquals(ROUTE_VERSION + 1L, result.getRecoveredRouteVersion());
        assertEquals(EPOCH, result.getExpectedEpoch());
        assertEquals(1000L, result.getDbAuthorizedEnd());
        assertTrue(result.isTerminal());
    }

    @Test
    public void shouldStayCreatedWhenRedisReadinessReturnsWrongBucket() {
        readinessManager = new RecordingReadinessManager(true, "other-bucket");
        service = new SlotRecoveryService(idService, readinessManager,
                isolationManager, store, new AtomicLongSupplier(clock));
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION, SlotRuntimeState.DB_ONLY, 1000L));

        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");
        try {
            service.verifyRedis(created.getSessionId(), "wrong ticket");
            fail("wrong redis bucket must not enter REDIS_READY");
        } catch (IllegalStateException expected) {
            assertEquals(SlotRecoveryStatus.CREATED,
                    service.get(created.getSessionId()).getStatus());
            assertEquals(0, isolationManager.isolateCalls);
        }
    }

    @Test
    public void shouldRejectRecoveryWhenOldEntryIsNotVerified() {
        isolationManager = new RecordingIsolationManager(false, false);
        service = new SlotRecoveryService(idService, readinessManager,
                isolationManager, store, new AtomicLongSupplier(clock));
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION, SlotRuntimeState.DB_ONLY, 1000L));

        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");
        service.verifyRedis(created.getSessionId(), "redis-init-ticket-002");
        try {
            service.isolateOldEntry(created.getSessionId(),
                    "proxy-close-ticket-002");
            fail("unverified old entry must not be isolated");
        } catch (IllegalStateException expected) {
            assertEquals(SlotRecoveryStatus.REDIS_READY,
                    service.get(created.getSessionId()).getStatus());
        }
    }

    @Test
    public void shouldRejectStaleSessionWhenRouteVersionChanged() {
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION, SlotRuntimeState.DB_ONLY, 1000L));
        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");
        service.verifyRedis(created.getSessionId(), "redis-init-ticket-003");

        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION + 1L,
                        SlotRuntimeState.DB_ONLY, 1000L));
        try {
            service.isolateOldEntry(created.getSessionId(),
                    "proxy-close-ticket-003");
            fail("stale route version must not continue");
        } catch (IllegalStateException expected) {
            assertEquals(SlotRecoveryStatus.REDIS_READY,
                    service.get(created.getSessionId()).getStatus());
        }
    }

    @Test
    public void shouldMarkSessionFailedWhenAuthorityRecoveryFails() {
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION, SlotRuntimeState.DB_ONLY, 1000L));
        when(idService.resumeSlotFromDbOnly(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, "operator-001",
                "redis repaired")).thenThrow(
                        new IllegalStateException("db optimistic lock conflict"));

        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");
        service.verifyRedis(created.getSessionId(), "redis-init-ticket-004");
        service.isolateOldEntry(created.getSessionId(),
                "proxy-close-ticket-004");

        try {
            service.recover(created.getSessionId());
            fail("authority failure must propagate");
        } catch (IllegalStateException expected) {
            SlotRecoverySession failed = service.get(created.getSessionId());
            assertEquals(SlotRecoveryStatus.FAILED, failed.getStatus());
            assertEquals("db optimistic lock conflict",
                    failed.getErrorMessage());
            assertTrue(failed.isTerminal());
        }
    }

    @Test
    public void shouldNotCancelSessionAfterApprovalHasBeenConsumed() {
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION, SlotRuntimeState.DB_ONLY, 1000L));
        when(idService.resumeSlotFromDbOnly(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, "operator-001",
                "redis repaired")).thenReturn(slot(EPOCH, ROUTE_VERSION + 1L,
                        SlotRuntimeState.NORMAL, 1000L));

        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");
        service.verifyRedis(created.getSessionId(), "redis-init-ticket-005");
        service.isolateOldEntry(created.getSessionId(),
                "proxy-close-ticket-005");
        SlotRecoverySession recovered = service.recover(
                created.getSessionId());

        try {
            service.cancel(recovered.getSessionId(), "misclick");
            fail("recovered session cannot be canceled");
        } catch (IllegalStateException expected) {
            assertEquals(SlotRecoveryStatus.RECOVERED,
                    service.get(created.getSessionId()).getStatus());
        }
    }

    @Test
    public void shouldAllowOnlyOneActiveRecoverySessionPerSlot() {
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                slot(EPOCH, ROUTE_VERSION, SlotRuntimeState.DB_ONLY, 1000L));
        SlotRecoverySession created = service.start(SCENE_ID, SLOT_ID, EPOCH,
                ROUTE_VERSION, NEW_BUCKET, principal, "redis repaired");

        try {
            service.start(SCENE_ID, SLOT_ID, EPOCH, ROUTE_VERSION,
                    "another-bucket", principal, "duplicate recovery");
            fail("active scope must be exclusive");
        } catch (IllegalStateException expected) {
            assertEquals(SlotRecoveryStatus.CREATED,
                    service.get(created.getSessionId()).getStatus());
        }
    }

    /** 构造指定身份和运行状态的槽。 */
    private static SlotState slot(long epoch, long routeVersion,
                                  SlotRuntimeState state,
                                  long authorizedEnd) {
        return new SlotState(SCENE_ID, SLOT_ID, epoch, routeVersion, state,
                Math.max(0L, authorizedEnd - 1L), authorizedEnd,
                "redis-owner", 10L);
    }

    /** 可记录调用并可控返回结果的 Redis 就绪适配器。 */
    private static final class RecordingReadinessManager
            implements RedisRecoveryReadinessManager {

        /** 是否返回 verified=true。 */
        private final boolean verified;

        /** 适配器实际验证到的 bucket。 */
        private final String bucket;

        private RecordingReadinessManager(boolean verified, String bucket) {
            this.verified = verified;
            this.bucket = bucket;
        }

        @Override
        public RedisRecoveryReadinessResult verify(
                RedisRecoveryReadinessCommand command) {
            return new RedisRecoveryReadinessResult(
                    command.getOperatorEvidence(), bucket, verified);
        }
    }

    /** 可记录调用并可控隔离结果的旧入口适配器。 */
    private static final class RecordingIsolationManager
            implements SlotEntryIsolationManager {

        /** isolate 是否返回 verified=true。 */
        private final boolean isolateVerified;

        /** 独立 verify 是否返回 true。 */
        private final boolean independentVerify;

        /** isolate 调用次数。 */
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

    /** Java 8 兼容时间源。 */
    private static final class AtomicLongSupplier
            implements java.util.function.LongSupplier {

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
