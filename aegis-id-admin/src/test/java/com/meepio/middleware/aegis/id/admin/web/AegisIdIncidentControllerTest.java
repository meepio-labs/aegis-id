package com.meepio.middleware.aegis.id.admin.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.meepio.middleware.aegis.id.admin.api.IncidentStatusRequest;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentStatus;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentTicketStatus;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 管理事件 HTTP API 的安全与审计测试。
 *
 * <p>事件 API 是值班入口，必须验证：</p>
 * <ol>
 *   <li>认证失败返回 401，权限不足返回 403；</li>
 *   <li>VIEWER 可以查看事件；</li>
 *   <li>ONCALL 可以接手事件，但只有 OPERATOR 及以上可以关闭；</li>
 *   <li>接手 / 关闭操作留下 SUBMITTED 和终态审计；</li>
 *   <li>事件不存在和状态冲突有明确 HTTP 语义。</li>
 * </ol>
 */
public class AegisIdIncidentControllerTest {

    private static final String TOKEN = "test-token";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InMemoryAdminAuditRecorder auditRecorder =
            new InMemoryAdminAuditRecorder(100);
    private AdminIncidentService incidentService;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        incidentService = new AdminIncidentService(
                new InMemoryAdminIncidentStore(100));
        mockMvc = mockMvc(AdminRole.ADMIN);
    }

    @Test
    public void shouldRequireAuthenticationForIncidentList() throws Exception {
        mockMvc.perform(get("/api/incidents"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    public void shouldAllowViewerToListAndGetIncident() throws Exception {
        AdminIncidentRecord incident = createIncident();
        MockMvc viewer = mockMvc(AdminRole.VIEWER);

        viewer.perform(get("/api/incidents")
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventId").value(incident.getEventId()))
                .andExpect(jsonPath("$[0].severity").value("P0"))
                .andExpect(jsonPath("$[0].recommendedApprovalType")
                        .value("PROMOTE_DB_ONLY"));

        viewer.perform(get("/api/incidents/{eventId}", incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sceneId").value("order"))
                .andExpect(jsonPath("$.slotId").value(3));
    }

    @Test
    public void shouldRejectInvalidQueryArguments() throws Exception {
        mockMvc.perform(get("/api/incidents")
                        .param("limit", "1001")
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        mockMvc.perform(get("/api/incidents")
                        .param("slotId", "256")
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void shouldReturnNotFoundForMissingIncident() throws Exception {
        mockMvc.perform(get("/api/incidents/missing")
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    public void shouldAcknowledgeOpenIncidentAndWriteAudit() throws Exception {
        AdminIncidentRecord incident = createIncident();
        MockMvc oncall = mockMvc(AdminRole.ONCALL);

        oncall.perform(post("/api/incidents/{eventId}/acknowledge",
                        incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request("OPS-001"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.status").value("PROCESSING"));

        // InMemory 审计查询接口只返回每个 operationId 的最新快照；
        // 完整 SUBMITTED/SUCCESS 历史由 MyBatis 审计测试验证。
        AdminAuditRecord success = auditRecorder.list(1).get(0);
        assertEquals("INCIDENT_ACKNOWLEDGE", success.getOperationType());
        assertEquals(AdminAuditStatus.SUCCESS, success.getStatus());
    }

    @Test
    public void shouldRejectAcknowledgeFromViewer() throws Exception {
        AdminIncidentRecord incident = createIncident();

        mockMvc(AdminRole.VIEWER).perform(post(
                        "/api/incidents/{eventId}/acknowledge",
                        incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request("OPS-001"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    public void shouldCloseProcessingIncidentAndRecordFailedAuditOnConflict()
            throws Exception {
        AdminIncidentRecord incident = createIncident();
        incidentService.acknowledge(incident.getEventId(), 2000L);
        String body = objectMapper.writeValueAsString(request(
                "root cause fixed; approval-001 consumed"));

        mockMvc.perform(post("/api/incidents/{eventId}/close", incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("CLOSED"));

        mockMvc.perform(post("/api/incidents/{eventId}/close", incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        // 同一毫秒内可能产生多条审计记录，InMemoryAdminAuditRecorder 的排序会退化为
        // operationId 倒序，因此不能依赖 list(3).get(0) 定位最后一条失败记录。
        // 这里按“操作类型 + 失败状态”精确查找，验证冲突请求确实落下了 FAILED 审计。
        AdminAuditRecord failed = auditRecorder.list(3).stream()
                .filter(record -> "INCIDENT_CLOSE".equals(record.getOperationType()))
                .filter(record -> AdminAuditStatus.FAILED == record.getStatus())
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "conflict close request must record a failed audit"));
        assertEquals("INCIDENT_CLOSE", failed.getOperationType());
        assertEquals(AdminAuditStatus.FAILED, failed.getStatus());
    }

    @Test
    public void shouldRejectCloseFromOncall() throws Exception {
        AdminIncidentRecord incident = createIncident();

        mockMvc(AdminRole.ONCALL).perform(post(
                        "/api/incidents/{eventId}/close", incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request("done"))))
                .andExpect(status().isForbidden());
    }

    @Test
    public void shouldRequireReasonForIncidentAction() throws Exception {
        AdminIncidentRecord incident = createIncident();

        mockMvc.perform(post("/api/incidents/{eventId}/acknowledge",
                        incident.getEventId())
                        .header(AegisIdIncidentController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request(" "))))
                .andExpect(status().isBadRequest());
    }

    private MockMvc mockMvc(AdminRole role) {
        AegisIdIncidentController controller = new AegisIdIncidentController(
                incidentService,
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "admin", "Admin",
                        role, "TEST_TOKEN"),
                auditRecorder);
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    private AdminIncidentRecord createIncident() {
        return incidentService.createFromCriticalReport(new ReconciliationReport(
                "order", 3, 1000L,
                Collections.singletonList(new ReconciliationIssue(
                        "REDIS_ALLOC_MISSING", ReconciliationSeverity.CRITICAL,
                        "critical", "100", "80"))), 2000L);
    }

    private static IncidentStatusRequest request(String reason) {
        IncidentStatusRequest request = new IncidentStatusRequest();
        request.setReason(reason);
        return request;
    }
}
