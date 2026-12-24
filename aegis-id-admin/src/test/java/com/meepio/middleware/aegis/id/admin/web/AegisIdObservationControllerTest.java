package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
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

import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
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
                        securityManager);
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
                        new NoObservationPermissionManager());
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
            if (permission == AdminPermission.OBSERVATION_REPORT_READ) {
                throw new AdminAuthorizationException(
                        "observation report permission is required");
            }
        }
    }
}
