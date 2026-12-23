package com.meepio.middleware.aegis.id.admin.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meepio.middleware.aegis.id.admin.api.CloseSceneRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateSceneRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.FreezeSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.PromoteDbOnlyRequest;
import com.meepio.middleware.aegis.id.admin.api.ReconcileRequest;
import com.meepio.middleware.aegis.id.admin.api.ResumeSlotRequest;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理控制面 API 的行为测试。
 *
 * <p>测试使用内存权威和内存原子拆段存储，重点验证控制面的协议边界：
 * Token 必须有效；写操作必须显式确认；promote 必须要求入口隔离；
 * 对账必须只读；所有写操作必须留下审计。</p>
 */
public class AegisIdAdminControllerTest {

    private static final String TOKEN = "test-admin-token";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private InMemoryAegisIdService service;
    private InMemoryAtomicSegmentStore segmentStore;
    private SegmentReconciler reconciler;
    private InMemoryAdminAuditRecorder auditRecorder;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        service = new InMemoryAegisIdService(new AegisIdSettings());
        segmentStore = new InMemoryAtomicSegmentStore();
        DefaultSegmentAllocator allocator = new DefaultSegmentAllocator(segmentStore);
        reconciler = new SegmentReconciler(service, allocator);

        auditRecorder = new InMemoryAdminAuditRecorder(100);
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, new AdminTokenVerifier(TOKEN), auditRecorder);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    @Test
    public void shouldRejectMissingOrInvalidToken() throws Exception {
        // 缺 Token 与错误 Token 都是 401；不区分具体原因，减少信息泄露。
        mockMvc.perform(get("/api/scenes/order"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/scenes/order")
                        .header(AegisIdAdminController.TOKEN_HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    public void shouldCreateSceneAndSlotWithExplicitConfirmation() throws Exception {
        CreateSceneRequest sceneRequest = new CreateSceneRequest();
        sceneRequest.setSceneId("order");
        sceneRequest.setMode(IdMode.UNIQUE_TREND);
        sceneRequest.setLayout(IdLayout.V1_SLOT8_SEQ55);
        sceneRequest.setInitialLocalSeq(0L);
        sceneRequest.setOwnerApp("order-app");
        sceneRequest.setConfirmed(true);
        sceneRequest.setOperator("ops");
        sceneRequest.setReason("initial scene");

        mockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sceneRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.sceneId").value("order"))
                .andExpect(jsonPath("$.result.mode").value("UNIQUE_TREND"));

        CreateSlotRequest slotRequest = new CreateSlotRequest();
        slotRequest.setSlotId(3);
        slotRequest.setEpoch(1L);
        slotRequest.setRouteVersion(1L);
        slotRequest.setOwner("redis-owner");
        slotRequest.setConfirmed(true);
        slotRequest.setOperator("ops");
        slotRequest.setReason("initial slot");

        mockMvc.perform(post("/api/scenes/order/slots")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(slotRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.slotId").value(3))
                .andExpect(jsonPath("$.result.epoch").value(1));
    }

    @Test
    public void shouldRejectCreateSceneWithoutConfirmation() throws Exception {
        CreateSceneRequest request = new CreateSceneRequest();
        request.setSceneId("order");
        request.setMode(IdMode.UNIQUE_TREND);
        request.setLayout(IdLayout.V1_SLOT8_SEQ55);
        request.setOwnerApp("order-app");
        request.setOperator("ops");
        request.setReason("forgot confirmation");

        mockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    @Test
    public void shouldFreezeSlotThenPromoteDbOnlyEpoch() throws Exception {
        prepareSceneSlotAndGrant("order", 3, "R-001", 100L);

        FreezeSlotRequest freezeRequest = new FreezeSlotRequest();
        freezeRequest.setOperator("oncall");
        freezeRequest.setReason("redis failover suspected");
        mockMvc.perform(post("/api/slots/order/3/freeze")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(freezeRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.runtimeState").value("FROZEN"));

        PromoteDbOnlyRequest promoteRequest = new PromoteDbOnlyRequest();
        promoteRequest.setExpectedEpoch(1L);
        promoteRequest.setSafeAuthorizedEnd(100L);
        promoteRequest.setEntryIsolated(true);
        promoteRequest.setApproved(true);
        promoteRequest.setConfirmText("PROMOTE_DB_ONLY");
        promoteRequest.setOperator("oncall");
        promoteRequest.setReason("redis rollback; skip uncertain tail");

        mockMvc.perform(post("/api/slots/order/3/promote-db-only")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(promoteRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.runtimeState").value("DB_ONLY"))
                .andExpect(jsonPath("$.result.epoch").value(2))
                .andExpect(jsonPath("$.result.authorizedEnd").value(100));
    }

    @Test
    public void shouldReturnConflictWhenPromotionUsesStaleEpoch() throws Exception {
        prepareSceneSlotAndGrant("order", 3, "R-001", 100L);
        service.freezeSlot("order", 3);

        PromoteDbOnlyRequest request = new PromoteDbOnlyRequest();
        request.setExpectedEpoch(99L);
        request.setSafeAuthorizedEnd(100L);
        request.setEntryIsolated(true);
        request.setApproved(true);
        request.setConfirmText("PROMOTE_DB_ONLY");
        request.setOperator("oncall");
        request.setReason("stale request");

        mockMvc.perform(post("/api/slots/order/3/promote-db-only")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    public void shouldReturnHealthyReconciliationReport() throws Exception {
        RangeGrant grant = prepareSceneSlotAndGrant("order", 3, "R-001", 100L);
        new DefaultSegmentAllocator(segmentStore).install(
                InstallSegmentCommand.first(grant, 1L, 1L));
        service.markRangeInstalled("R-001");

        ReconcileRequest request = new ReconcileRequest();
        request.setSceneId("order");
        request.setSlotId(3);
        request.setOperator("oncall");
        request.setReason("routine check");

        mockMvc.perform(post("/api/reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.sceneId").value("order"))
                .andExpect(jsonPath("$.result.healthy").value(true));
    }

    @Test
    public void shouldRecordAdminOperationsInAudit() throws Exception {
        CreateSceneRequest request = new CreateSceneRequest();
        request.setSceneId("order");
        request.setMode(IdMode.UNIQUE_TREND);
        request.setLayout(IdLayout.V1_SLOT8_SEQ55);
        request.setOwnerApp("order-app");
        request.setConfirmed(true);
        request.setOperator("ops");
        request.setReason("audit test");

        mockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operationId").exists());

        // 不直接读取 MockHttpServletResponse，避免测试源码绑定 javax/jakarta
        // Servlet API；从审计记录取 operationId 也能验证控制器写入审计。
        String operationId = auditRecorder.list(1).get(0).getOperationId();

        mockMvc.perform(get("/api/audits/operations/" + operationId)
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operationId").value(operationId))
                .andExpect(jsonPath("$.operationType").value("CREATE_SCENE"))
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    public void shouldReturnNotFoundForMissingScene() throws Exception {
        mockMvc.perform(get("/api/scenes/missing")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    public void shouldRequireApprovalToResumeFrozenSlot() throws Exception {
        prepareSceneSlotAndGrant("order", 3, "R-001", 100L);
        service.freezeSlot("order", 3);

        ResumeSlotRequest request = new ResumeSlotRequest();
        request.setOperator("oncall");
        request.setReason("root cause fixed");

        mockMvc.perform(post("/api/slots/order/3/resume")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    @Test
    public void shouldRequireApprovalAndConfirmTextToCloseScene() throws Exception {
        prepareSceneSlotAndGrant("order", 3, "R-001", 100L);

        CloseSceneRequest request = new CloseSceneRequest();
        request.setOperator("ops");
        request.setReason("scene decommission");

        mockMvc.perform(post("/api/scenes/order/close")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    /**
     * 准备一个最小可用槽。
     *
     * <p>Step 1：创建场景契约；Step 2：创建槽；Step 3：DB 授权 [0,size)。
     * 返回授权对象，供测试安装 Redis 状态或推进 DB_ONLY。</p>
     */
    private RangeGrant prepareSceneSlotAndGrant(String sceneId, int slotId,
                                                String rangeId, long size) {
        service.createScene(sceneId, IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "app");
        service.createSlot(sceneId, slotId, 1L, 1L, "owner");
        return service.authorize(sceneId, slotId, rangeId, size,
                "owner", rangeId + ":fingerprint");
    }
}
