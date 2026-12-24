package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.audit.InMemoryAdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.reportexport.InMemoryReportExportStore;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportService;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportStatus;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportTask;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportType;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReport;
import com.meepio.middleware.aegis.id.core.reconcile.business.InMemoryBusinessIdSampleReportStore;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Collections;
import java.util.Date;
import java.util.concurrent.Executor;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 报表导出 HTTP 边界测试。
 *
 * <p>导出 API 是“读取型高危动作”：认证、权限、审计和下载协议必须在
 * Controller 层固定，不能依赖前端或调用方自觉。测试覆盖：</p>
 * <ol>
 *   <li>未认证请求 401；</li>
 *   <li>无提交权限 403；</li>
 *   <li>OPERATOR 可提交、查询和下载；</li>
 *   <li>PENDING 任务不能下载，避免暴露半成品。</li>
 * </ol>
 */
public class AegisIdReportExportControllerTest {

    private static final String TOKEN = "test-operator-token";
    private static final String SUBMIT_BODY =
            "{\"type\":\"BUSINESS_SUMMARY\",\"sceneId\":\"order\","
                    + "\"historyLimit\":100,\"reason\":\"audit ticket\"}";

    private InMemoryReportExportStore store;
    private InMemoryBusinessIdSampleReportStore businessStore;
    private InMemoryAdminAuditRecorder auditRecorder;
    private ReportExportService service;
    private MockMvc mockMvc;

    @Before
    public void setUp() {
        store = new InMemoryReportExportStore(100);
        businessStore = new InMemoryBusinessIdSampleReportStore(100);
        auditRecorder = new InMemoryAdminAuditRecorder(100);
        service = new ReportExportService(store, null, businessStore,
                directExecutor());
        mockMvc = mockMvc(AdminRole.OPERATOR);
    }

    /** 验证提交、查询和下载的完整调用链，并检查提交审计为成功。 */
    @Test
    public void shouldSubmitQueryAndDownloadCsv() throws Exception {
        businessStore.record(new BusinessIdSampleReport("report-001",
                "order", IdMode.UNIQUE_TREND, "order-db", 10, 100L,
                Collections.singletonList(new ReconciliationIssue(
                        "SAMPLE_INFO", ReconciliationSeverity.INFO,
                        "sample checked", "slot=3", "ok"))));

        String location = mockMvc.perform(post("/api/report-exports")
                        .header(AegisIdReportExportController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SUBMIT_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.rowCount").value(1))
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);

        ReportExportTask task = service.list(1).get(0);
        mockMvc.perform(get("/api/report-exports")
                        .header(AegisIdReportExportController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].taskId").value(task.getTaskId()));

        mockMvc.perform(get("/api/report-exports/{taskId}",
                        task.getTaskId())
                        .header(AegisIdReportExportController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));

        mockMvc.perform(get("/api/report-exports/{taskId}/content",
                        task.getTaskId())
                        .header(AegisIdReportExportController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/csv;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=aegis-report-"
                                + task.getTaskId() + ".csv"))
                .andExpect(content().string(service.getContent(
                        task.getTaskId())));

        assertEquals(AdminAuditStatus.SUCCESS,
                auditRecorder.list(1).get(0).getStatus());
        assertEquals("REPORT_EXPORT_SUBMIT",
                auditRecorder.list(1).get(0).getOperationType());
    }

    /** 验证未认证请求不能触发导出，也不会留下管理审计。 */
    @Test
    public void shouldRejectUnauthenticatedRequest() throws Exception {
        mockMvc.perform(post("/api/report-exports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SUBMIT_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        assertEquals(0, auditRecorder.list(10).size());
        assertEquals(0, service.list(10).size());
    }

    /** 验证 VIEWER 只有查看权限，不能提交导出任务。 */
    @Test
    public void shouldRejectViewerWithoutSubmitPermission() throws Exception {
        mockMvc(AdminRole.VIEWER).perform(post("/api/report-exports")
                        .header(AegisIdReportExportController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(SUBMIT_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertEquals(0, service.list(10).size());
    }

    /**
     * 验证非成功任务下载返回 404。
     *
     * <p>对外只区分“可下载”和“不可下载”，不暴露任务内部是排队、执行中
     * 还是失败的细节，避免调用方基于半成品内容做错误决策。</p>
     */
    @Test
    public void shouldReturnNotFoundForPendingContent() throws Exception {
        ReportExportTask task = pendingTask("pending-task");
        store.create(task);

        mockMvc.perform(get("/api/report-exports/{taskId}/content",
                        task.getTaskId())
                        .header(AegisIdReportExportController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private MockMvc mockMvc(AdminRole role) {
        AdminSecurityManager securityManager =
                new StaticTokenAdminSecurityManager(
                        new AdminTokenVerifier(TOKEN), "operator-001",
                        "Operator", role, "LOCAL_TOKEN");
        AegisIdReportExportController controller =
                new AegisIdReportExportController(service, securityManager,
                        auditRecorder);
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    private static Executor directExecutor() {
        return new Executor() {
            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
    }

    private static ReportExportTask pendingTask(String taskId) {
        ReportExportTask task = new ReportExportTask();
        task.setTaskId(taskId);
        task.setType(ReportExportType.BUSINESS_SUMMARY);
        task.setSceneId("order");
        task.setHistoryLimit(100);
        task.setRequesterId("operator-001");
        task.setRequesterSource("LOCAL_TOKEN");
        task.setReason("audit ticket");
        task.setStatus(ReportExportStatus.PENDING);
        task.setRowCount(0);
        task.setCreatedAtMillis(100L);
        task.setUpdatedAtMillis(100L);
        task.setRecordedAt(new Date(100L));
        return task;
    }
}
