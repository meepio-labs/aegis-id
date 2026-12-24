package com.meepio.middleware.aegis.id.admin.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meepio.middleware.aegis.id.admin.api.ApprovalDecisionRequest;
import com.meepio.middleware.aegis.id.admin.api.AuditExportRequest;
import com.meepio.middleware.aegis.id.admin.api.CloseSceneRequest;
import com.meepio.middleware.aegis.id.admin.api.BusinessReconcileRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateSceneRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateApprovalRequest;
import com.meepio.middleware.aegis.id.admin.api.FreezeSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.PromoteDbOnlyRequest;
import com.meepio.middleware.aegis.id.admin.api.RecoverDbOnlyRequest;
import com.meepio.middleware.aegis.id.admin.api.ReconcileRequest;
import com.meepio.middleware.aegis.id.admin.api.ResumeSlotRequest;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalRecord;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.approval.InMemoryAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthenticationException;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthorizationException;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceStatus;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionRecord;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSample;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReader;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.business.InMemoryBusinessIdSampleReportStore;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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

    @Test
    public void shouldListScenesWithPaginationAndFilters() throws Exception {
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        service.createScene("payment", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "payment-app");

        mockMvc.perform(get("/api/scenes")
                        .queryParam("limit", "1")
                        .queryParam("offset", "1")
                        .queryParam("status", "ACTIVE")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sceneId").value("payment"));

        mockMvc.perform(get("/api/scenes")
                        .queryParam("ownerApp", "payment-app")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sceneId").value("payment"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
    }

    @Test
    public void shouldRejectInvalidScenePagination() throws Exception {
        mockMvc.perform(get("/api/scenes")
                        .queryParam("limit", "0")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    @Test
    public void shouldListSlotsInSlotIdOrder() throws Exception {
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        service.createSlot("order", 5, 1L, 1L, "owner-5");
        service.createSlot("order", 1, 1L, 1L, "owner-1");

        mockMvc.perform(get("/api/scenes/order/slots")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slotId").value(1))
                .andExpect(jsonPath("$[1].slotId").value(5));
    }

    @Test
    public void shouldReturnNotFoundWhenListingSlotsForUnknownScene() throws Exception {
        mockMvc.perform(get("/api/scenes/missing/slots")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    public void shouldReturnServiceUnavailableWhenStrictServiceIsMissing() throws Exception {
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");

        mockMvc.perform(get("/api/scenes/order/strict-sequence")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("STRICT_CONTIGUOUS_UNAVAILABLE"));
    }

    @Test
    public void shouldExposeStrictSequenceStateThroughOptionalService() throws Exception {
        StrictContiguousIdService strictService = new StrictContiguousIdService() {
            @Override
            public long nextId(String sceneId) {
                throw new UnsupportedOperationException("read-only test service");
            }

            @Override
            public com.meepio.middleware.aegis.id.core.model.Scene getScene(String sceneId) {
                throw new UnsupportedOperationException("read-only test service");
            }

            @Override
            public StrictSequenceState getSequence(String sceneId) {
                return new StrictSequenceState(sceneId, 10L,
                        IdLayout.V1_SLOT8_SEQ55.maxSequence(),
                        StrictSequenceStatus.ACTIVE);
            }

            @Override
            public void closeScene(String sceneId) {
                throw new UnsupportedOperationException("read-only test service");
            }
        };
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore,
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "admin", "Admin",
                        AdminRole.ADMIN, "TEST_TOKEN"),
                strictService, auditRecorder);
        MockMvc strictMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        strictMockMvc.perform(get("/api/scenes/invoice/strict-sequence")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sceneId").value("invoice"))
                .andExpect(jsonPath("$.currentSeq").value(10))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    /**
     * 宿主没有提供业务样本 Reader 时，业务对账端点必须返回 503。
     *
     * <p>这里不能返回空报告或 healthy=true：两者都会让调用方误以为已经
     * 完成对账。缺失 Reader 是装配问题，不是对账结果。</p>
     */
    @Test
    public void shouldReturnServiceUnavailableWhenBusinessReaderIsMissing()
            throws Exception {
        BusinessReconcileRequest request = businessReconcileRequest("order", 100);

        mockMvc.perform(post("/api/business-reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("RECONCILER_UNAVAILABLE"));
    }

    /**
     * 装配业务样本 Reader 后，业务对账应返回报告并写入管理审计。
     *
     * <p>执行链路：</p>
     * <ol>
     *   <li>创建可解释的平台授权和 alloc 观测；</li>
     *   <li>提供两条业务样本；</li>
     *   <li>调用业务对账端点；</li>
     *   <li>验证报告健康并检查审计状态。</li>
     * </ol>
     */
    @Test
    public void shouldReconcileBusinessSamplesAndRecordAudit() throws Exception {
        seedExplainedOrderScene();
        BusinessIdSampleReconciler businessReconciler = new BusinessIdSampleReconciler(
                service, new FixedBusinessReader(Arrays.asList(
                        new BusinessIdSample("order", "order-001", 3L << 55, 1L),
                        new BusinessIdSample("order", "order-002", (3L << 55) | 1L, 2L))),
                null);
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore,
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "admin", "Admin",
                        AdminRole.ADMIN, "TEST_TOKEN"),
                null, businessReconciler, auditRecorder);
        MockMvc businessMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        businessMockMvc.perform(post("/api/business-reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                businessReconcileRequest("order", 100))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.sceneId").value("order"))
                .andExpect(jsonPath("$.result.mode").value("UNIQUE_TREND"))
                .andExpect(jsonPath("$.result.sourceName").value("order-db"))
                .andExpect(jsonPath("$.result.sampleCount").value(2))
                .andExpect(jsonPath("$.result.healthy").value(true))
                .andExpect(jsonPath("$.result.critical").value(false));

        AdminAuditRecord audit = auditRecorder.list(1).get(0);
        org.junit.Assert.assertEquals("BUSINESS_RECONCILE",
                audit.getOperationType());
        org.junit.Assert.assertEquals(AdminAuditStatus.SUCCESS, audit.getStatus());
        org.junit.Assert.assertEquals("admin", audit.getOperator());
    }

    /**
     * 业务对账报告必须先生成、再持久化，并能通过历史接口独立查询。
     *
     * <p>执行链路：</p>
     * <ol>
     *   <li>提供业务样本 Reader 和报告存储；</li>
     *   <li>POST 触发业务抽样对账；</li>
     *   <li>从存储取得 reportId，证明报告已经落库；</li>
     *   <li>GET 列表和详情都能返回同一份报告。</li>
     * </ol>
     */
    @Test
    public void shouldPersistBusinessReportAndExposeHistoryApi() throws Exception {
        seedExplainedOrderScene();
        InMemoryBusinessIdSampleReportStore businessReportStore =
                new InMemoryBusinessIdSampleReportStore(10);
        BusinessIdSampleReconciler businessReconciler = new BusinessIdSampleReconciler(
                service, new FixedBusinessReader(Arrays.asList(
                        new BusinessIdSample("order", "order-001", 3L << 55, 1L),
                        new BusinessIdSample("order", "order-002",
                                (3L << 55) | 1L, 2L))),
                null);
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore,
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "admin", "Admin",
                        AdminRole.ADMIN, "TEST_TOKEN"),
                null, businessReconciler, businessReportStore,
                approvalService, auditRecorder);
        MockMvc businessMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        businessMockMvc.perform(post("/api/business-reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                businessReconcileRequest("order", 100))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        BusinessIdSampleReportStore expectedStore = businessReportStore;
        String reportId = expectedStore.list(1, null).get(0).getReportId();

        businessMockMvc.perform(get("/api/business-reconciliations")
                        .queryParam("limit", "10")
                        .queryParam("sceneId", "order")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reportId").value(reportId))
                .andExpect(jsonPath("$[0].sceneId").value("order"))
                .andExpect(jsonPath("$[0].sampleCount").value(2))
                .andExpect(jsonPath("$[0].healthy").value(true));

        businessMockMvc.perform(get("/api/business-reconciliations/{reportId}",
                        reportId)
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reportId").value(reportId))
                .andExpect(jsonPath("$.sceneId").value("order"))
                .andExpect(jsonPath("$.sourceName").value("order-db"));
    }

    /**
     * 旧构造路径没有业务报告存储时，历史查询必须显式 503。
     *
     * <p>不能返回空列表：空列表会让调用方误以为“没有历史报告”，而真实
     * 语义是“平台没有装配历史查询能力”。</p>
     */
    @Test
    public void shouldReturnServiceUnavailableWhenBusinessReportStoreIsMissing()
            throws Exception {
        mockMvc.perform(get("/api/business-reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("RECONCILER_UNAVAILABLE"));
    }

    /** 业务对账历史列表的分页范围与其他历史接口保持一致。 */
    @Test
    public void shouldRejectInvalidBusinessReportPagination() throws Exception {
        mockMvc.perform(get("/api/business-reconciliations")
                        .queryParam("limit", "0")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    /** 查询不存在的业务报告必须返回 404，而不是空对象。 */
    @Test
    public void shouldReturnNotFoundForMissingBusinessReport() throws Exception {
        seedExplainedOrderScene();
        InMemoryBusinessIdSampleReportStore businessReportStore =
                new InMemoryBusinessIdSampleReportStore(10);
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore,
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "admin", "Admin",
                        AdminRole.ADMIN, "TEST_TOKEN"),
                null, null, businessReportStore, approvalService, auditRecorder);
        MockMvc businessMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        businessMockMvc.perform(get("/api/business-reconciliations/missing")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    /**
     * VIEWER 触发业务对账必须被拒绝，并留下越权审计。
     *
     * <p>业务采样会读取业务数据并消耗平台查询资源，因此复用
     * RECONCILIATION_EXECUTE 权限，而不是仅要求登录成功。</p>
     */
    @Test
    public void shouldRejectBusinessReconcileWhenPrincipalLacksPermission()
            throws Exception {
        AdminSecurityManager noPermissionManager =
                new AdminSecurityManager() {
                    @Override
                    public AdminPrincipal authenticate(String presentedToken) {
                        if (!TOKEN.equals(presentedToken)) {
                            throw new AdminAuthenticationException("invalid token");
                        }
                        return new AdminPrincipal("no-permission-001",
                                "No Permission", java.util.Collections.emptySet(),
                                "TEST", java.util.Collections.emptyMap());
                    }

                    @Override
                    public void requirePermission(AdminPrincipal principal,
                            com.meepio.middleware.aegis.id.admin.security.AdminPermission permission) {
                        throw new AdminAuthorizationException(
                                "principal lacks " + permission.name());
                    }
                };
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore, noPermissionManager, auditRecorder);
        MockMvc viewerMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        viewerMockMvc.perform(post("/api/business-reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                businessReconcileRequest("order", 100))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        AdminAuditRecord denied = auditRecorder.list(1).get(0);
        org.junit.Assert.assertEquals(
                "ACCESS_DENIED:RECONCILIATION_EXECUTE", denied.getOperationType());
        org.junit.Assert.assertEquals(AdminAuditStatus.FAILED, denied.getStatus());
    }

    private static final String TOKEN = "test-admin-token";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private InMemoryAegisIdService service;
    private InMemoryAtomicSegmentStore segmentStore;
    private SegmentReconciler reconciler;
    private ReconciliationReportStore reportStore;
    private InMemoryAdminAuditRecorder auditRecorder;
    private AdminApprovalService approvalService;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        service = new InMemoryAegisIdService(new AegisIdSettings());
        segmentStore = new InMemoryAtomicSegmentStore();
        DefaultSegmentAllocator allocator = new DefaultSegmentAllocator(segmentStore);
        reconciler = new SegmentReconciler(service, allocator);
        reportStore = new InMemoryReconciliationReportStore(100);

        auditRecorder = new InMemoryAdminAuditRecorder(100);
        approvalService = new AdminApprovalService(
                new InMemoryAdminApprovalStore(100));
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore,
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "local-admin",
                        "Local Admin", AdminRole.ADMIN, "LOCAL_TOKEN"),
                null, null, approvalService, auditRecorder);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    /** 构造一个合法的业务采样对账请求。 */
    private static BusinessReconcileRequest businessReconcileRequest(
            String sceneId, int sampleLimit) {
        BusinessReconcileRequest request = new BusinessReconcileRequest();
        request.setSceneId(sceneId);
        request.setSampleLimit(sampleLimit);
        request.setReason("business sample reconciliation");
        return request;
    }

    /**
     * 直接准备一张已通过审批的审批单。
     *
     * <p>测试中的 HTTP 主体是 local-admin，因此这里用 approver-001 作为
     * 第二审批人，验证“发起人与审批人必须分离”。审批单的 targetSnapshot
     * 使用显式快照，避免测试依赖权威状态的 JSON 格式。</p>
     */
    private String approvedApprovalId(String operationType,
                                      String sceneId,
                                      Integer slotId) {
        CreateApprovalRequest request = new CreateApprovalRequest();
        request.setOperationType(operationType);
        request.setSceneId(sceneId);
        request.setSlotId(slotId);
        request.setReason("test approved operation");
        request.setTargetSnapshot("scene=" + sceneId
                + (slotId == null ? "" : ",slot=" + slotId));
        AdminApprovalRecord submitted = approvalService.submit(request,
                principal("local-admin"), "test target", 1L);
        approvalService.approve(submitted.getApprovalId(),
                principal("approver-001"), "approved for test", 2L);
        return submitted.getApprovalId();
    }

    /** 构造服务端主体；测试不信任请求体 operator 字段。 */
    private static AdminPrincipal principal(String userId) {
        return new AdminPrincipal(userId, userId,
                java.util.Collections.singleton(AdminRole.ADMIN),
                "TEST", java.util.Collections.<String, String>emptyMap());
    }

    /** 创建一个能区分发起人和审批人的 MockMvc。 */
    private MockMvc dualPrincipalMockMvc() {
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore,
                new DualTokenAdminSecurityManager(), null, null,
                approvalService, auditRecorder);
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    /** 提交并审批一张 CREATE_SCENE 单，返回待消费的 approvalId。 */
    private String submitAndApproveCreateScene(MockMvc targetMockMvc,
                                               String sceneId,
                                               String approverToken)
            throws Exception {
        CreateApprovalRequest approvalRequest = new CreateApprovalRequest();
        approvalRequest.setOperationType("CREATE_SCENE");
        approvalRequest.setSceneId(sceneId);
        approvalRequest.setReason("create production scene");
        approvalRequest.setTargetSnapshot("scene=" + sceneId);

        MvcResult submitResult = targetMockMvc.perform(post("/api/approvals")
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(approvalRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("PENDING"))
                .andReturn();
        String approvalId = objectMapper.readTree(
                submitResult.getResponse().getContentAsString())
                .path("result").path("approvalId").asText();

        ApprovalDecisionRequest decision = new ApprovalDecisionRequest();
        decision.setReason("approval test");
        decision.setDecisionReason("business contract confirmed");
        targetMockMvc.perform(post("/api/approvals/" + approvalId + "/approve")
                        .header(AegisIdAdminController.TOKEN_HEADER, approverToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(decision)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("APPROVED"));
        return approvalId;
    }

    /**
     * 双主体 Token 安全管理器。
     *
     * <p>生产 SSO 不应复用该实现；这里只是为了验证 HTTP 审批协议中，
     * 发起人和审批人来自服务端认证主体且必须分离。</p>
     */
    private static final class DualTokenAdminSecurityManager
            implements AdminSecurityManager {
        private final Map<String, AdminPrincipal> principals =
                new HashMap<String, AdminPrincipal>();

        private DualTokenAdminSecurityManager() {
            principals.put("requester-token", principal("requester-001"));
            principals.put("approver-token", principal("approver-001"));
        }

        @Override
        public AdminPrincipal authenticate(String presentedToken) {
            AdminPrincipal principal = principals.get(presentedToken);
            if (principal == null) {
                throw new AdminAuthenticationException("unknown token");
            }
            return principal;
        }

        @Override
        public void requirePermission(AdminPrincipal principal,
                AdminPermission permission) {
            if (principal == null || !AdminRole.ADMIN.implies(permission)) {
                throw new AdminAuthorizationException("permission denied");
            }
        }
    }

    /**
     * 构造可解释的 order 场景。
     *
     * <p>平台状态为：slot=3、DB 授权 [0,100)、alloc 观测 [0,40)。
     * 因此 sequence 0 和 1 都能被 DB 与 Redis/JVM 观测解释。</p>
     */
    private void seedExplainedOrderScene() {
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        service.createSlot("order", 3, 1L, 1L, "redis-owner");
        RangeGrant grant = service.authorize("order", 3, "R-001", 100L,
                "redis-owner", "R-001:redis-owner");
        service.markRangeInstalled(grant.getRangeId());
        service.recordAllocation(new AllocObservation("A-001", "order", 3, 1L,
                "R-001", 0L, 40L, "jvm-1"));
    }

    /** 固定业务样本 Reader，模拟宿主从业务表读取样本。 */
    private static final class FixedBusinessReader
            implements BusinessIdSampleReader {
        private final java.util.List<BusinessIdSample> samples;

        private FixedBusinessReader(java.util.List<BusinessIdSample> samples) {
            this.samples = samples;
        }

        @Override
        public String sourceName() {
            return "order-db";
        }

        @Override
        public java.util.List<BusinessIdSample> readSamples(
                String sceneId, int limit) {
            return new java.util.ArrayList<BusinessIdSample>(samples);
        }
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

    /**
     * 已认证但无写权限时必须返回 403，并留下可解释的越权审计。
     *
     * <p>这里刻意让请求体携带 operator=admin，证明请求方不能通过旧字段
     * 提升权限或伪造审计操作人。</p>
     */
    @Test
    public void shouldRejectWriteAndAuditWhenPrincipalLacksPermission() throws Exception {
        StaticTokenAdminSecurityManager viewerManager =
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "viewer-001",
                        "Viewer", AdminRole.VIEWER, "TEST_TOKEN");
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore, viewerManager, auditRecorder);
        MockMvc viewerMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        CreateSceneRequest request = new CreateSceneRequest();
        request.setSceneId("order");
        request.setMode(IdMode.UNIQUE_TREND);
        request.setLayout(IdLayout.V1_SLOT8_SEQ55);
        request.setOwnerApp("order-app");
        request.setConfirmed(true);
        request.setOperator("spoofed-admin");
        request.setReason("try write");

        viewerMockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        AdminAuditRecord denied = auditRecorder.list(1).get(0);
        org.junit.Assert.assertEquals("ACCESS_DENIED:SCENE_WRITE",
                denied.getOperationType());
        org.junit.Assert.assertEquals("viewer-001", denied.getOperator());
        org.junit.Assert.assertEquals("TEST_TOKEN", denied.getPrincipalSource());
        org.junit.Assert.assertEquals(AdminAuditStatus.FAILED, denied.getStatus());
    }

    @Test
    public void shouldCreateSceneOnlyAfterDualApprovalAndRejectReuse()
            throws Exception {
        MockMvc approvalMockMvc = dualPrincipalMockMvc();
        String approvalId = submitAndApproveCreateScene(
                approvalMockMvc, "order", "approver-token");

        CreateSceneRequest request = new CreateSceneRequest();
        request.setSceneId("order");
        request.setMode(IdMode.UNIQUE_TREND);
        request.setLayout(IdLayout.V1_SLOT8_SEQ55);
        request.setOwnerApp("order-app");
        request.setConfirmed(true);
        request.setReason("approved by second reviewer");
        request.setApprovalId(approvalId);

        approvalMockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.sceneId").value("order"));

        approvalMockMvc.perform(get("/api/approvals/" + approvalId)
                        .header(AegisIdAdminController.TOKEN_HEADER, "approver-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONSUMED"));

        // 同一张审批单不能再次用于任何高危动作。即使底层动作幂等失败，
        // consume 也会先因 CONSUMED 状态返回 409。
        approvalMockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    public void shouldRejectApprovalWhenRequesterApprovesOwnRequest()
            throws Exception {
        MockMvc approvalMockMvc = dualPrincipalMockMvc();
        CreateApprovalRequest approvalRequest = new CreateApprovalRequest();
        approvalRequest.setOperationType("CREATE_SCENE");
        approvalRequest.setSceneId("order");
        approvalRequest.setReason("self approval must fail");
        approvalRequest.setTargetSnapshot("scene=order");

        MvcResult submitResult = approvalMockMvc.perform(post("/api/approvals")
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(approvalRequest)))
                .andExpect(status().isOk())
                .andReturn();
        String approvalId = objectMapper.readTree(
                submitResult.getResponse().getContentAsString())
                .path("result").path("approvalId").asText();

        ApprovalDecisionRequest decision = new ApprovalDecisionRequest();
        decision.setReason("self approval");
        decision.setDecisionReason("same user tries to approve");
        approvalMockMvc.perform(post("/api/approvals/" + approvalId + "/approve")
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(decision)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        approvalMockMvc.perform(get("/api/approvals/" + approvalId)
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    public void shouldRejectHighRiskActionWhenApprovalTargetDoesNotMatch()
            throws Exception {
        MockMvc approvalMockMvc = dualPrincipalMockMvc();
        String approvalId = submitAndApproveCreateScene(
                approvalMockMvc, "order", "approver-token");

        CreateSceneRequest request = new CreateSceneRequest();
        request.setSceneId("payment");
        request.setMode(IdMode.UNIQUE_TREND);
        request.setLayout(IdLayout.V1_SLOT8_SEQ55);
        request.setOwnerApp("payment-app");
        request.setConfirmed(true);
        request.setReason("wrong target scene");
        request.setApprovalId(approvalId);

        approvalMockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, "requester-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        // 目标不匹配不能消费审批单；后续正确目标仍可使用。
        approvalMockMvc.perform(get("/api/approvals/" + approvalId)
                        .header(AegisIdAdminController.TOKEN_HEADER, "approver-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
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
        sceneRequest.setApprovalId(
                approvedApprovalId("CREATE_SCENE", "order", null));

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
        promoteRequest.setApprovalId(
                approvedApprovalId("PROMOTE_DB_ONLY", "order", 3));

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
    public void shouldRecoverDbOnlyWithApprovalAndNewRouteVersion() throws Exception {
        prepareSceneSlotAndGrant("order", 3, "R-001", 100L);
        service.freezeSlot("order", 3);
        service.promoteEpochToDbOnly("order", 3, 1L, 100L,
                "operator", "redis rollback");

        RecoverDbOnlyRequest request = new RecoverDbOnlyRequest();
        request.setExpectedEpoch(2L);
        request.setExpectedRouteVersion(2L);
        request.setNewRedisBucket("aegis:order:3:v2");
        request.setRedisReady(true);
        request.setOldEntryStopped(true);
        request.setApproved(true);
        request.setConfirmText("RECOVER_DB_ONLY");
        request.setOperator("operator");
        request.setReason("redis rebuilt and verified");
        request.setApprovalId(
                approvedApprovalId("RECOVER_DB_ONLY", "order", 3));

        mockMvc.perform(post("/api/slots/order/3/recover-db-only")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.runtimeState").value("NORMAL"))
                .andExpect(jsonPath("$.result.epoch").value(2))
                .andExpect(jsonPath("$.result.routeVersion").value(3))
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
        request.setApprovalId(
                approvedApprovalId("PROMOTE_DB_ONLY", "order", 3));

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

    /**
     * 手动对账后必须能从管理 API 查询执行记录。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>手动触发一次健康对账；</li>
     *   <li>从存储中取得 reportId；</li>
     *   <li>列表接口返回该记录；</li>
     *   <li>详情接口返回状态、耗时和差异明细；</li>
     *   <li>不存在的 reportId 返回 404。</li>
     * </ol>
     */
    @Test
    public void shouldStoreAndQueryManualReconciliationRecord() throws Exception {
        RangeGrant grant = prepareSceneSlotAndGrant("order", 3, "R-001", 100L);
        new DefaultSegmentAllocator(segmentStore).install(
                InstallSegmentCommand.first(grant, 1L, 1L));
        service.markRangeInstalled("R-001");

        ReconcileRequest request = new ReconcileRequest();
        request.setSceneId("order");
        request.setSlotId(3);
        request.setOperator("oncall");
        request.setReason("record check");

        mockMvc.perform(post("/api/reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        ReconciliationExecutionRecord record = reportStore.list(
                1, "order", 3, ReconciliationExecutionStatus.SUCCESS).get(0);

        mockMvc.perform(get("/api/reconciliations")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reportId").value(record.getReportId()))
                .andExpect(jsonPath("$[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$[0].healthy").value(true))
                .andExpect(jsonPath("$[0].durationMillis").exists());

        mockMvc.perform(get("/api/reconciliations/{reportId}", record.getReportId())
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reportId").value(record.getReportId()))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.issueCount").value(0))
                .andExpect(jsonPath("$.issues").isArray());

        mockMvc.perform(get("/api/reconciliations/not-exist")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    /**
     * 验证列表过滤条件和差异明细序列化。
     *
     * <p>记录由测试直接写入，用于稳定验证 API 的查询契约；真实记录来源
     * 由手动/定时对账测试覆盖。</p>
     */
    @Test
    public void shouldFilterReconciliationRecordsAndReturnIssueDetails() throws Exception {
        ReconciliationIssue info = new ReconciliationIssue("INFO_CODE",
                ReconciliationSeverity.INFO, "info message", "expected", "observed");
        ReconciliationIssue critical = new ReconciliationIssue("CRITICAL_CODE",
                ReconciliationSeverity.CRITICAL, "critical message",
                "expected", "observed");
        ReconciliationReport report = new ReconciliationReport("order", 3,
                1000L, Arrays.asList(info, critical));
        reportStore.record(ReconciliationExecutionRecord.success(
                "report-success", report, 1000L, 1005L));
        reportStore.record(ReconciliationExecutionRecord.failure(
                "report-failure", "order", 4, 2000L, 2003L,
                "simulated failure"));
        reportStore.record(ReconciliationExecutionRecord.failure(
                "report-other-scene", "payment", 3, 3000L, 3002L,
                "other scene"));

        mockMvc.perform(get("/api/reconciliations")
                        .param("status", "FAILED")
                        .param("sceneId", "order")
                        .param("slotId", "4")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reportId").value("report-failure"))
                .andExpect(jsonPath("$[0].errorMessage").value("simulated failure"));

        mockMvc.perform(get("/api/reconciliations/report-success")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.healthy").value(false))
                .andExpect(jsonPath("$.critical").value(true))
                .andExpect(jsonPath("$.infoCount").value(1))
                .andExpect(jsonPath("$.criticalCount").value(1))
                .andExpect(jsonPath("$.issues[0].code").value("INFO_CODE"))
                .andExpect(jsonPath("$.issues[1].code").value("CRITICAL_CODE"));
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
        request.setApprovalId(
                approvedApprovalId("CREATE_SCENE", "order", null));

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

    /**
     * 请求体 operator 已废弃：审计必须使用服务端认证出的主体。
     *
     * <p>该请求不设置 operator，验证新协议只强制 reason；随后检查审计中的
     * operator / principalSource，证明其来自旧构造器包装出的 local-admin。</p>
     */
    @Test
    public void shouldUseAuthenticatedPrincipalWhenRequestOperatorIsAbsent() throws Exception {
        CreateSceneRequest request = new CreateSceneRequest();
        request.setSceneId("order");
        request.setMode(IdMode.UNIQUE_TREND);
        request.setLayout(IdLayout.V1_SLOT8_SEQ55);
        request.setOwnerApp("order-app");
        request.setConfirmed(true);
        request.setReason("trusted operator test");
        request.setApprovalId(
                approvedApprovalId("CREATE_SCENE", "order", null));

        mockMvc.perform(post("/api/scenes")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operationId").exists());

        AdminAuditRecord record = auditRecorder.list(1).get(0);
        org.junit.Assert.assertEquals("local-admin", record.getOperator());
        org.junit.Assert.assertEquals("LOCAL_TOKEN", record.getPrincipalSource());
        org.junit.Assert.assertEquals("CREATE_SCENE", record.getOperationType());
        org.junit.Assert.assertEquals(AdminAuditStatus.SUCCESS, record.getStatus());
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
     * 审计导出必须按条件生成 CSV，并且导出动作本身留下 SUCCESS 审计。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>预置 order / payment 两个场景的审计；</li>
     *   <li>按 scene=order、operation=CREATE_SCENE、status=SUCCESS 导出；</li>
     *   <li>响应只包含 order 那一行，payment 被过滤；</li>
     *   <li>导出完成后，审计存储中新增一条 AUDIT_EXPORT / SUCCESS。</li>
     * </ol>
     *
     * <p>reason 包含逗号和引号，用于验证 CSV 转义不会破坏列结构。</p>
     */
    @Test
    public void shouldExportFilteredAuditsAsCsvAndAuditExportAction()
            throws Exception {
        auditRecorder.record(new AdminAuditRecord(
                "audit-order-001", "CREATE_SCENE", "order", null,
                "operator-a", "LOCAL_TOKEN", "reason, \"important\"",
                AdminAuditStatus.SUCCESS, 1000L, "scene created"));
        auditRecorder.record(new AdminAuditRecord(
                "audit-payment-001", "CREATE_SCENE", "payment", null,
                "operator-b", "LOCAL_TOKEN", "other scene",
                AdminAuditStatus.SUCCESS, 2000L, "scene created"));

        AuditExportRequest request = new AuditExportRequest();
        request.setSceneId("order");
        request.setOperationType("CREATE_SCENE");
        request.setStatus(AdminAuditStatus.SUCCESS);
        request.setFromTimestampMillis(1000L);
        request.setToTimestampMillis(2000L);
        request.setReason("quarterly audit export");

        mockMvc.perform(post("/api/audits/exports")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=aegis-admin-audit.csv"))
                .andExpect(result -> {
                    String csv = result.getResponse().getContentAsString();
                    assertTrue(csv.startsWith(
                            "operationId,operationType,sceneId,slotId,operator,"));
                    assertTrue(csv.contains("audit-order-001"));
                    assertTrue(csv.contains("\"reason, \"\"important\"\"\""));
                    assertFalse(csv.contains("audit-payment-001"));
                });

        AdminAuditRecord exportAudit = auditRecorder.list(1).get(0);
        assertEquals("AUDIT_EXPORT", exportAudit.getOperationType());
        assertEquals(AdminAuditStatus.SUCCESS, exportAudit.getStatus());
        assertEquals("exported 1 rows", exportAudit.getMessage());
    }

    /**
     * AUDIT_EXPORT 是独立高危权限；只有审计查看权的 VIEWER 不能导出。
     *
     * <p>被拒绝的请求也必须留下 ACCESS_DENIED:AUDIT_EXPORT 审计，
     * 便于安全侧发现越权尝试。</p>
     */
    @Test
    public void shouldRejectAuditExportForViewerAndRecordDeniedAction()
            throws Exception {
        StaticTokenAdminSecurityManager viewerManager =
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "viewer-001",
                        "Viewer", AdminRole.VIEWER, "TEST_TOKEN");
        AegisIdAdminController controller = new AegisIdAdminController(
                service, reconciler, reportStore, viewerManager, auditRecorder);
        MockMvc viewerMockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        AuditExportRequest request = new AuditExportRequest();
        request.setReason("viewer tries export");

        viewerMockMvc.perform(post("/api/audits/exports")
                        .header(AegisIdAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        AdminAuditRecord denied = auditRecorder.list(1).get(0);
        assertEquals("ACCESS_DENIED:AUDIT_EXPORT", denied.getOperationType());
        assertEquals(AdminAuditStatus.FAILED, denied.getStatus());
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
