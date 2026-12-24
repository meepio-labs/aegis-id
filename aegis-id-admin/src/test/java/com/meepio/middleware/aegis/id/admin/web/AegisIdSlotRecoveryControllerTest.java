package com.meepio.middleware.aegis.id.admin.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meepio.middleware.aegis.id.admin.api.CreateApprovalRequest;
import com.meepio.middleware.aegis.id.admin.api.RecoverSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.StartSlotRecoveryRequest;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalRecord;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalStatus;
import com.meepio.middleware.aegis.id.admin.approval.InMemoryAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.failover.ManualSlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.recovery.InMemorySlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.recovery.ManualRedisRecoveryReadinessManager;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryQuery;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryService;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoverySession;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStatus;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * DB_ONLY 恢复编排 HTTP API 测试。
 *
 * <p>控制器是恢复协议的最后一道控制面边界。测试重点不是覆盖每个字段，
 * 而是验证四个安全不变量：</p>
 * <ol>
 *   <li>未认证请求不能触达服务，也不能产生审计噪声；</li>
 *   <li>创建会话必须把服务端认证主体传给服务层，不能信任请求体身份；</li>
 *   <li>只有 OLD_ENTRY_ISOLATED 会话才消费 RECOVER_DB_ONLY 审批；</li>
 *   <li>每个写动作留下 SUBMITTED -> SUCCESS / FAILED 审计链。</li>
 * </ol>
 */
public class AegisIdSlotRecoveryControllerTest {

    /** 测试 Token。 */
    private static final String TOKEN = "test-admin-token";

    /** 目标场景。 */
    private static final String SCENE_ID = "order";

    /** 目标槽。 */
    private static final int SLOT_ID = 3;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 权威发号服务 mock；编排服务本身使用真实实现。 */
    private AegisIdService idService;

    /** 真实恢复编排服务；底层权威依赖用 mock 隔离。 */
    private SlotRecoveryService recoveryService;

    /** 恢复会话存储；控制器测试需要手工构造中间状态。 */
    private SlotRecoveryStore recoveryStore;

    /** 固定时间源，保证会话状态推进可预测。 */
    private AtomicLong clock;

    /** 真实内存审批服务；用于验证审批一次性消费。 */
    private AdminApprovalService approvalService;

    /** 内存审计，便于检查 SUBMITTED / 终态。 */
    private InMemoryAdminAuditRecorder auditRecorder;

    /** HTTP 测试环境。 */
    private MockMvc mockMvc;

    /** 与静态 Token 对应的发起人。 */
    private AdminPrincipal operator;

    /** 第二审批人，证明发起人与审批人分离。 */
    private AdminPrincipal approver;

    @Before
    public void setUp() {
        idService = mock(AegisIdService.class);
        recoveryStore = new InMemorySlotRecoveryStore(100);
        clock = new AtomicLong(100L);
        recoveryService = new SlotRecoveryService(idService,
                new ManualRedisRecoveryReadinessManager(),
                new ManualSlotEntryIsolationManager(), recoveryStore,
                new java.util.function.LongSupplier() {
                    @Override
                    public long getAsLong() {
                        return clock.incrementAndGet();
                    }
                });
        approvalService = new AdminApprovalService(
                new InMemoryAdminApprovalStore(100));
        auditRecorder = new InMemoryAdminAuditRecorder(100);
        operator = new AdminPrincipal("operator-001", "Operator",
                Collections.singleton(AdminRole.OPERATOR), "LOCAL_TOKEN",
                Collections.<String, String>emptyMap());
        approver = new AdminPrincipal("approver-001", "Approver",
                Collections.singleton(AdminRole.ADMIN), "LOCAL_TOKEN",
                Collections.<String, String>emptyMap());

        AegisIdSlotRecoveryController controller =
                new AegisIdSlotRecoveryController(
                        recoveryService,
                        new StaticTokenAdminSecurityManager(
                                new AdminTokenVerifier(TOKEN),
                                operator.getUserId(), operator.getDisplayName(),
                                AdminRole.OPERATOR, operator.getSourceType()),
                        approvalService, auditRecorder);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    @Test
    public void shouldCreateRecoverySessionWithServerAuthenticatedOperator()
            throws Exception {
        when(idService.getScene(SCENE_ID)).thenReturn(new Scene(SCENE_ID,
                IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55, 0L,
                "order-app"));
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                dbOnlySlot());

        StartSlotRecoveryRequest request = new StartSlotRecoveryRequest();
        request.setExpectedEpoch(18L);
        request.setExpectedRouteVersion(7L);
        request.setNewRedisBucket("redis-bucket-new");
        request.setReason("redis repaired");

        mockMvc.perform(post("/api/slots/order/3/recovery-sessions")
                        .header(AegisIdSlotRecoveryController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.sessionId").isNotEmpty());

        SlotRecoverySession stored = recoveryService.list(new SlotRecoveryQuery(
                1, SCENE_ID, Integer.valueOf(SLOT_ID), null)).get(0);
        assertEquals(SlotRecoveryStatus.CREATED, stored.getStatus());
        assertEquals("operator-001", stored.getOperator());
        assertEquals("redis-bucket-new", stored.getNewRedisBucket());
        AdminAuditRecord audit = auditRecorder.list(1).get(0);
        assertEquals("SLOT_RECOVERY_START", audit.getOperationType());
        assertEquals(AdminAuditStatus.SUCCESS, audit.getStatus());
        assertEquals("operator-001", audit.getOperator());
    }

    @Test
    public void shouldConsumeApprovalOnlyAfterOldEntryIsolation()
            throws Exception {
        SlotRecoverySession created = created("session-002");
        SlotRecoverySession redisReady = created.withRedisReady(
                "redis-init-ticket", 101L);
        SlotRecoverySession isolated = redisReady.withOldEntryIsolated(
                "proxy-close-ticket", 102L);
        assertTrue(recoveryStore.insert(created));
        assertTrue(recoveryStore.update("session-002",
                SlotRecoveryStatus.CREATED, redisReady));
        assertTrue(recoveryStore.update("session-002",
                SlotRecoveryStatus.REDIS_READY, isolated));
        when(idService.getScene(SCENE_ID)).thenReturn(new Scene(SCENE_ID,
                IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55, 0L,
                "order-app"));
        when(idService.getSlotState(SCENE_ID, SLOT_ID)).thenReturn(
                dbOnlySlot());
        when(idService.resumeSlotFromDbOnly(SCENE_ID, SLOT_ID, 18L, 7L,
                "redis-bucket-new", "operator-001", "redis repaired"))
                .thenReturn(slot(18L, 8L, SlotRuntimeState.NORMAL));
        String approvalId = approvedRecoveryApproval("session-002");

        RecoverSlotRequest request = new RecoverSlotRequest();
        request.setApprovalId(approvalId);
        request.setApproved(true);
        request.setConfirmText("RECOVER_DB_ONLY");
        request.setReason("redis repaired");

        mockMvc.perform(post("/api/slot-recoveries/session-002/recover")
                        .header(AegisIdSlotRecoveryController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status")
                        .value(SlotRecoveryStatus.RECOVERED.name()));

        AdminApprovalRecord record = approvalService.get(approvalId);
        assertEquals(AdminApprovalStatus.CONSUMED, record.getStatus());
        assertEquals(SlotRecoveryStatus.RECOVERED,
                recoveryService.get("session-002").getStatus());
        AdminAuditRecord audit = auditRecorder.list(1).get(0);
        assertEquals("SLOT_RECOVERY_RECOVER", audit.getOperationType());
        assertEquals(AdminAuditStatus.SUCCESS, audit.getStatus());
    }

    @Test
    public void shouldNotConsumeApprovalWhenSessionIsNotIsolated()
            throws Exception {
        SlotRecoverySession createdSession = created("session-003");
        SlotRecoverySession redisReady = createdSession.withRedisReady(
                "redis-init-ticket", 101L);
        assertTrue(recoveryStore.insert(createdSession));
        assertTrue(recoveryStore.update("session-003",
                SlotRecoveryStatus.CREATED, redisReady));
        String approvalId = approvedRecoveryApproval("session-003");

        RecoverSlotRequest request = new RecoverSlotRequest();
        request.setApprovalId(approvalId);
        request.setApproved(true);
        request.setConfirmText("RECOVER_DB_ONLY");
        request.setReason("redis repaired");

        mockMvc.perform(post("/api/slot-recoveries/session-003/recover")
                        .header(AegisIdSlotRecoveryController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        assertEquals(AdminApprovalStatus.APPROVED,
                approvalService.get(approvalId).getStatus());
        assertEquals(SlotRecoveryStatus.REDIS_READY,
                recoveryService.get("session-003").getStatus());
        AdminAuditRecord audit = auditRecorder.list(1).get(0);
        assertEquals(AdminAuditStatus.FAILED, audit.getStatus());
    }

    @Test
    public void shouldRejectUnauthenticatedRequestWithoutAuditOrServiceCall()
            throws Exception {
        StartSlotRecoveryRequest request = new StartSlotRecoveryRequest();
        request.setExpectedEpoch(18L);
        request.setExpectedRouteVersion(7L);
        request.setNewRedisBucket("redis-bucket-new");
        request.setReason("redis repaired");

        mockMvc.perform(post("/api/slots/order/3/recovery-sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        verify(idService, Mockito.never()).getScene(Mockito.anyString());
        assertTrue(auditRecorder.list(10).isEmpty());
    }

    @Test
    public void shouldQueryRecoverySessionsWithSlotReadPermission()
            throws Exception {
        SlotRecoverySession created = created("session-004");
        assertTrue(recoveryStore.insert(created));

        mockMvc.perform(get("/api/slot-recoveries")
                        .param("limit", "10")
                        .param("sceneId", SCENE_ID)
                        .param("slotId", String.valueOf(SLOT_ID))
                        .param("status", SlotRecoveryStatus.CREATED.name())
                        .header(AegisIdSlotRecoveryController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sessionId").value("session-004"));

        assertEquals(SlotRecoveryStatus.CREATED,
                recoveryService.get("session-004").getStatus());
    }

    /**
     * 创建并通过一张 RECOVER_DB_ONLY 审批单。
     *
     * <p>targetSnapshot 显式写入 sessionId，便于把审批和恢复会话关联起来。
     * 审批人使用 approver，确保测试本身遵守双人复核。</p>
     */
    private String approvedRecoveryApproval(String sessionId) {
        CreateApprovalRequest request = new CreateApprovalRequest();
        request.setOperationType("RECOVER_DB_ONLY");
        request.setSceneId(SCENE_ID);
        request.setSlotId(Integer.valueOf(SLOT_ID));
        request.setTargetSnapshot("sessionId=" + sessionId);
        request.setReason("redis repaired");
        AdminApprovalRecord pending = approvalService.submit(request, operator,
                "sessionId=" + sessionId, 100L);
        return approvalService.approve(pending.getApprovalId(), approver,
                "redis and proxy are verified", 101L).getApprovalId();
    }

    /** 构造 CREATED 恢复会话。 */
    private static SlotRecoverySession created(String sessionId) {
        return SlotRecoverySession.created(sessionId, SCENE_ID, SLOT_ID,
                18L, 7L, 1000L, "redis-bucket-new", "operator-001",
                "redis repaired", 100L);
    }

    /** 构造 DB_ONLY 权威槽状态。 */
    private static SlotState dbOnlySlot() {
        return slot(18L, 7L, SlotRuntimeState.DB_ONLY);
    }

    /** 构造指定身份和状态的槽。 */
    private static SlotState slot(long epoch, long routeVersion,
                                  SlotRuntimeState state) {
        return new SlotState(SCENE_ID, SLOT_ID, epoch, routeVersion, state,
                999L, 1000L, "redis-owner", 10L);
    }
}
