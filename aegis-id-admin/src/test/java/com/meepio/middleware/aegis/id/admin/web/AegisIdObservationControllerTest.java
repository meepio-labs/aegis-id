package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReport;
import com.meepio.middleware.aegis.id.admin.observation.ObservationSnapshot;
import com.meepio.middleware.aegis.id.admin.observation.ObservationTrendReport;
import com.meepio.middleware.aegis.id.admin.observation.ObservationTrendService;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 生产观测报表 HTTP 边界测试。
 *
 * <p>报表虽然是只读能力，但它包含重复证据、业务键、容量和故障窗口，
 * 因此必须独立授权。测试验证：</p>
 * <ol>
 *   <li>未认证请求返回 401，且不读取任何权威状态；</li>
 *   <li>权限不足返回 403；</li>
 *   <li>认证且具备 OBSERVATION_REPORT_READ 时返回完整快照；</li>
 *   <li>limit 超出 [1,1000] 时拒绝，避免控制台变成全量扫描入口。</li>
 * </ol>
 */
public class AegisIdObservationControllerTest {

    private static final String TOKEN = "test-admin-token";
    private static final String SCENE_ID = "order";

    private AegisIdService idService;
    private ObservationReportService reportService;
    private ObservationTrendService trendService;
    private com.meepio.middleware.aegis.id.admin.observation.ObservationSnapshotStore trendStore;
    private ObservationAlertService alertService;
    private AdminAuditRecorder auditRecorder;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        idService = mock(AegisIdService.class);
        AdminConsoleProperties properties = new AdminConsoleProperties();
        properties.getObservation().setStallWarningAfterMillis(60_000L);
        properties.getObservation().setCapacityWarnPercent(70);
        properties.getObservation().setCapacityCriticalPercent(90);
        reportService = new ObservationReportService(idService, null, null,
                null, properties);
        trendStore = new com.meepio.middleware.aegis.id.admin.observation.InMemoryObservationSnapshotStore(
                100);
        trendService = new ObservationTrendService(trendStore);
        alertService = new ObservationAlertService(
                new AdminIncidentService(new InMemoryAdminIncidentStore(100)),
                properties);
        auditRecorder = mock(AdminAuditRecorder.class);

        AdminPrincipal viewer = new AdminPrincipal("viewer-001", "Viewer",
                Collections.singleton(AdminRole.VIEWER), "LOCAL_TOKEN",
                Collections.<String, String>emptyMap());
        AdminSecurityManager securityManager =
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN),
                        viewer.getUserId(), viewer.getDisplayName(),
                        AdminRole.VIEWER, viewer.getSourceType());

        AegisIdObservationController controller =
                new AegisIdObservationController(reportService,
                        trendService, alertService, securityManager,
                        auditRecorder);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    @Test
    public void shouldReturnObservationReportForViewer() throws Exception {
        when(idService.getScene(SCENE_ID)).thenReturn(new Scene(SCENE_ID,
                IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55, 0L, "order-app"));
        when(idService.listSlots(SCENE_ID)).thenReturn(Arrays.asList(
                new SlotState(SCENE_ID, 3, 18L, 7L,
                        SlotRuntimeState.NORMAL, 1000L, 1200L, "owner-a", 1L)));

        mockMvc.perform(get("/api/observation/report")
                        .queryParam("sceneId", SCENE_ID)
                        .queryParam("limit", "100")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sceneId").value(SCENE_ID))
                .andExpect(jsonPath("$.slotCount").value(1))
                .andExpect(jsonPath("$.reconciliationHistoryAvailable")
                        .value(false))
                .andExpect(jsonPath("$.summary.confirmedDuplicateCount")
                        .value(0));
    }

    @Test
    public void shouldRejectUnauthenticatedRequestBeforeReadingAuthority()
            throws Exception {
        mockMvc.perform(get("/api/observation/report")
                        .queryParam("sceneId", SCENE_ID))
                .andExpect(status().isUnauthorized());

        verify(idService, never()).getScene(SCENE_ID);
    }

    @Test
    public void shouldRejectPrincipalWithoutObservationPermission()
            throws Exception {
        AegisIdObservationController controller =
                new AegisIdObservationController(reportService,
                        trendService, alertService,
                        new NoObservationPermissionManager(), auditRecorder);
        MockMvc local = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        local.perform(get("/api/observation/report")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isForbidden());
    }

    @Test
    public void shouldRejectInvalidHistoryLimit() throws Exception {
        mockMvc.perform(get("/api/observation/report")
                        .queryParam("limit", "1001")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isBadRequest());

        verify(idService, never()).listScenes(
                org.mockito.ArgumentMatchers.any());
    }

    /** 查看趋势是只读能力，VIEWER 默认可用，但 dataComplete 必须原样返回。 */
    @Test
    public void shouldReturnTrendForViewer() throws Exception {
        ObservationReport report = new ObservationReport(
                100L, SCENE_ID, 100, 1, 1, false, false, false,
                new ObservationReport.Summary(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
                Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList());
        trendStore.insert(ObservationSnapshot.fromReport("snapshot-001",
                report));

        mockMvc.perform(get("/api/observation/trend")
                        .queryParam("sceneId", SCENE_ID)
                        .queryParam("fromMillis", "0")
                        .queryParam("toMillis", "1000")
                        .queryParam("bucketMillis", "100")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sceneId").value(SCENE_ID))
                .andExpect(jsonPath("$.dataComplete").value(false))
                .andExpect(jsonPath("$.snapshotCount").value(1));
    }

    /**
     * 手动告警评估会创建管理事件，因此 VIEWER 必须被拒绝。
     *
     * <p>该接口虽然不改变发号权威状态，但事件会进入值班工作台并可能
     * 触发工单，必须与只读报表和趋势权限分开。</p>
     */
    @Test
    public void shouldRejectViewerForAlertEvaluation() throws Exception {
        mockMvc.perform(post("/api/observation/alerts/evaluate")
                        .queryParam("sceneId", SCENE_ID)
                        .queryParam("reason", "verify observation alert")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isForbidden());
    }

    /** ONCALL 可以手动评估，且必须留下 SUBMITTED -> SUCCESS 审计链。 */
    @Test
    public void shouldEvaluateAlertsForOnCallWithAudit() throws Exception {
        AdminPrincipal onCall = new AdminPrincipal("oncall-001", "OnCall",
                Collections.singleton(AdminRole.ONCALL), "LOCAL_TOKEN",
                Collections.<String, String>emptyMap());
        AdminSecurityManager onCallManager =
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN),
                        onCall.getUserId(), onCall.getDisplayName(),
                        AdminRole.ONCALL, onCall.getSourceType());
        AegisIdObservationController controller =
                new AegisIdObservationController(reportService,
                        trendService, alertService, onCallManager,
                        auditRecorder);
        MockMvc local = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        when(idService.getScene(SCENE_ID)).thenReturn(new Scene(SCENE_ID,
                IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55, 0L, "order-app"));
        when(idService.listSlots(SCENE_ID)).thenReturn(Collections.singletonList(
                new SlotState(SCENE_ID, 3, 18L, 7L,
                        SlotRuntimeState.NORMAL, 1000L, 1200L, "owner-a", 1L)));
        local.perform(post("/api/observation/alerts/evaluate")
                        .queryParam("sceneId", SCENE_ID)
                        .queryParam("reason", "verify observation alert")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].criticalCodes[0]")
                        .value("OBS_SLOT_STALLED"));

        org.mockito.ArgumentCaptor<AdminAuditRecord> captor =
                org.mockito.ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.SUBMITTED,
                captor.getAllValues().get(0).getStatus());
        assertEquals(AdminAuditStatus.SUCCESS,
                captor.getAllValues().get(1).getStatus());
        assertEquals("OBSERVATION_ALERT_EVALUATE",
                captor.getAllValues().get(1).getOperationType());
    }

    /**
     * 事件中心关闭时，告警服务不装配。
     *
     * <p>该场景不能伪造“评估成功且没有事件”，否则值班人员会把能力缺失
     * 误读为健康。接口必须在调用时返回 503，并且不写 SUBMITTED 审计。</p>
     */
    @Test
    public void shouldReturnServiceUnavailableWhenAlertServiceMissing()
            throws Exception {
        AdminPrincipal onCall = new AdminPrincipal("oncall-002", "OnCall",
                Collections.singleton(AdminRole.ONCALL), "LOCAL_TOKEN",
                Collections.<String, String>emptyMap());
        AdminSecurityManager onCallManager =
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN),
                        onCall.getUserId(), onCall.getDisplayName(),
                        AdminRole.ONCALL, onCall.getSourceType());
        AegisIdObservationController controller =
                new AegisIdObservationController(reportService,
                        trendService, null, onCallManager, auditRecorder);
        MockMvc local = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();

        local.perform(post("/api/observation/alerts/evaluate")
                        .queryParam("sceneId", SCENE_ID)
                        .queryParam("reason", "incident center disabled")
                        .header(AegisIdObservationController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code")
                        .value("OBSERVATION_ALERT_UNAVAILABLE"));

        verify(auditRecorder, never()).record(any(AdminAuditRecord.class));
    }

    /** 只允许认证成功但没有报表权限的主体，用于验证 403 边界。 */
    private static final class NoObservationPermissionManager
            implements AdminSecurityManager {

        @Override
        public AdminPrincipal authenticate(String presentedToken) {
            if (!TOKEN.equals(presentedToken)) {
                throw new AdminAuthenticationException("invalid credential");
            }
            return new AdminPrincipal("limited-001", "Limited",
                    Collections.<AdminRole>emptySet(), "LOCAL_TOKEN",
                    Collections.<String, String>emptyMap());
        }

        @Override
        public void requirePermission(AdminPrincipal principal,
                AdminPermission permission) {
            if (permission == AdminPermission.OBSERVATION_REPORT_READ
                    || permission == AdminPermission.OBSERVATION_TREND_READ
                    || permission == AdminPermission.OBSERVATION_ALERT_EVALUATE) {
                throw new AdminAuthorizationException(
                        "observation report permission is required");
            }
        }
    }
}
