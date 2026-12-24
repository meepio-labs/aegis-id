package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.AdminOperationResponse;
import com.meepio.middleware.aegis.id.admin.api.ReportExportRequest;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportTask;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportStatus;
import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportService;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 报表异步导出 HTTP API。
 *
 * <p>控制器只负责认证、权限、参数边界、审计包装和下载响应头。CSV 内容、
 * 任务状态机和失败语义全部在 {@link ReportExportService} 中实现，避免
 * API、控制台和运维脚本出现三套导出逻辑。</p>
 *
 * <p>安全边界：</p>
 * <ul>
 *   <li>提交任务必须具备 REPORT_EXPORT_SUBMIT；</li>
 *   <li>查询任务和下载内容必须具备 REPORT_EXPORT_READ；</li>
 *   <li>请求人来自服务端认证主体，不信任请求体；</li>
 *   <li>只允许下载 SUCCESS 任务，不返回失败任务的半成品内容。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/report-exports")
public final class AegisIdReportExportController {

    /** 与其他管理 API 一致的认证请求头。 */
    public static final String TOKEN_HEADER = "X-Aegis-Admin-Token";

    /** 导出任务服务。 */
    private final ReportExportService exportService;

    /** 服务端安全管理器。 */
    private final AdminSecurityManager securityManager;

    /** 管理操作审计；提交导出属于可追踪的读取型高危动作。 */
    private final AdminAuditRecorder auditRecorder;

    public AegisIdReportExportController(ReportExportService exportService,
                                         AdminSecurityManager securityManager,
                                         AdminAuditRecorder auditRecorder) {
        if (exportService == null) {
            throw new IllegalArgumentException(
                    "exportService must not be null");
        }
        if (securityManager == null) {
            throw new IllegalArgumentException(
                    "securityManager must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException(
                    "auditRecorder must not be null");
        }
        this.exportService = exportService;
        this.securityManager = securityManager;
        this.auditRecorder = auditRecorder;
    }

    /**
     * 提交异步导出任务。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证并检查 REPORT_EXPORT_SUBMIT；</li>
     *   <li>校验任务类型、历史窗口和 targetReportId 匹配关系；</li>
     *   <li>写 SUBMITTED 审计；</li>
     *   <li>先持久化 PENDING 任务，再投递后台执行；</li>
     *   <li>提交成功写 SUCCESS 审计并返回任务快照。</li>
     * </ol>
     *
     * <p>这里的 SUCCESS 表示“任务已成功受理”，不表示 CSV 已经生成。调用方
     * 必须继续查询任务状态，SUCCESS 任务才能下载内容。</p>
     */
    @PostMapping
    public AdminOperationResponse<ReportExportTask> submit(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody ReportExportRequest request) {
        AdminPrincipal principal = authenticate(token,
                AdminPermission.REPORT_EXPORT_SUBMIT);
        request.validate();

        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(
                operationId, "REPORT_EXPORT_SUBMIT",
                request.normalizedSceneId(), null, principal.getUserId(),
                principal.getSourceType(), request.getReason(),
                AdminAuditStatus.SUBMITTED, System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            ReportExportTask task = exportService.submit(request, principal);
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.SUCCESS, System.currentTimeMillis(),
                    "submitted export task " + task.getTaskId()));
            return new AdminOperationResponse<ReportExportTask>(
                    operationId, "SUCCESS", task);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.FAILED, System.currentTimeMillis(),
                    ex.getMessage()));
            throw ex;
        }
    }

    /**
     * 查询最近导出任务。
     *
     * <p>列表只返回任务元数据，不返回 CSV 内容。这样控制台刷新任务列表
     * 不会把大字段拉入内存，也不会把已导出的敏感内容二次暴露。</p>
     */
    @GetMapping
    public List<ReportExportTask> list(
            @RequestParam(defaultValue = "100") int limit,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.REPORT_EXPORT_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and 1000");
        }
        return exportService.list(limit);
    }

    /** 查询单个导出任务状态；不存在时映射 404。 */
    @GetMapping("/{taskId}")
    public ReportExportTask get(
            @PathVariable String taskId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.REPORT_EXPORT_READ);
        ReportExportTask task = exportService.get(taskId);
        if (task == null) {
            throw new AegisIdException(
                    "report export task not found: " + taskId);
        }
        return task;
    }

    /**
     * 下载成功任务的 CSV。
     *
     * <p>执行流程：认证 -> 查询任务 -> 校验 SUCCESS 状态 -> 读取内容 ->
     * 返回 UTF-8 CSV。FAILED / PENDING / RUNNING 任务均返回 404，不暴露
     * 是否存在半成品内容。</p>
     */
    @GetMapping("/{taskId}/content")
    public ResponseEntity<String> content(
            @PathVariable String taskId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.REPORT_EXPORT_READ);
        ReportExportTask task = requireTask(taskId);
        if (task.getStatus() != ReportExportStatus.SUCCESS) {
            throw new AegisIdException(
                    "report export task not found: " + taskId);
        }
        String content = exportService.getContent(taskId);
        if (content == null) {
            throw new AegisIdException(
                    "report export content not found: " + taskId);
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.valueOf("text/csv;charset=UTF-8"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=aegis-report-" + taskId + ".csv");
        return ResponseEntity.status(200).headers(headers).body(content);
    }

    /** 认证并检查能力权限。 */
    private AdminPrincipal authenticate(String token,
            AdminPermission permission) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal, permission);
        return principal;
    }

    private ReportExportTask requireTask(String taskId) {
        ReportExportTask task = exportService.get(taskId);
        if (task == null) {
            throw new AegisIdException(
                    "report export task not found: " + taskId);
        }
        return task;
    }
}
