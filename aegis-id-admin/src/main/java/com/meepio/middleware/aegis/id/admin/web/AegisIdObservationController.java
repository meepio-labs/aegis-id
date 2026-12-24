package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.AdminOperationResponse;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotificationResult;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotificationService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReport;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportQuery;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationTrendReport;
import com.meepio.middleware.aegis.id.admin.observation.ObservationTrendService;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 生产观测报表 HTTP API。
 *
 * <p>控制器只做认证、权限校验和参数边界，不在 HTTP 层推导任何业务结论。
 * 重复 / 风险、跳号估算、停滞原因、恢复耗时和容量水位全部由
 * {@link ObservationReportService} 从持久化证据聚合，避免同一套判断逻辑
 * 在 API、控制台和运维脚本中出现三个版本。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>认证请求并检查 OBSERVATION_REPORT_READ；</li>
 *   <li>校验 historyLimit 在 [1,1000]，防止控制台触发全量扫描；</li>
 *   <li>归一化 sceneId（空白视为全部场景）；</li>
 *   <li>调用只读聚合服务返回报表。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/observation")
public final class AegisIdObservationController {

    /** 与其他管理 API 一致的认证请求头。 */
    public static final String TOKEN_HEADER = "X-Aegis-Admin-Token";

    /** 报表聚合服务。 */
    private final ObservationReportService reportService;

    /** 趋势聚合服务。 */
    private final ObservationTrendService trendService;

    /** 告警评估服务。 */
    private final ObservationAlertService alertService;

    /** 可选事件服务；手动通知前必须先读取已落库事件。 */
    private final AdminIncidentService incidentService;

    /** 可选告警通知服务；未配置通知通道时为 null。 */
    private final ObservationAlertNotificationService notificationService;

    /** 服务端安全管理器，负责认证和权限判断。 */
    private final AdminSecurityManager securityManager;

    /** 手动告警评估审计。 */
    private final AdminAuditRecorder auditRecorder;

    /**
     * 构造观测 API。
     *
     * <p>alertService 允许为空：事件中心可被演练环境显式关闭。此时报表和
     * 趋势仍然可用，手动告警评估在调用时返回 503，而不是启动失败或伪造
     * “评估成功、没有事件”。</p>
     */

    public AegisIdObservationController(
            ObservationReportService reportService,
            ObservationTrendService trendService,
            ObservationAlertService alertService,
            AdminSecurityManager securityManager,
            AdminAuditRecorder auditRecorder) {
        this(reportService, trendService, alertService, null, null,
                securityManager, auditRecorder);
    }

    /**
     * 构造观测 API 的完整形态。
     *
     * <p>incidentService 与 notificationService 都允许为空：报表、趋势
     * 和告警评估可以独立工作。只有手动通知接口要求两者同时可用，
     * 缺失时返回 503，而不是发送一个没有事件证据的空通知。</p>
     */
    public AegisIdObservationController(
            ObservationReportService reportService,
            ObservationTrendService trendService,
            ObservationAlertService alertService,
            AdminIncidentService incidentService,
            ObservationAlertNotificationService notificationService,
            AdminSecurityManager securityManager,
            AdminAuditRecorder auditRecorder) {
        if (reportService == null) {
            throw new IllegalArgumentException(
                    "reportService must not be null");
        }
        if (securityManager == null) {
            throw new IllegalArgumentException(
                    "securityManager must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException("auditRecorder must not be null");
        }
        this.reportService = reportService;
        this.trendService = trendService;
        this.alertService = alertService;
        this.incidentService = incidentService;
        this.notificationService = notificationService;
        this.securityManager = securityManager;
        this.auditRecorder = auditRecorder;
    }

    /**
     * 生成一次观测报表快照。
     *
     * <p>报表是只读接口，因此不写管理审计。返回顶部的三个
     * historyAvailable 字段必须先看：如果证据源缺失，空列表只能表示
     * “看不到证据”，不能解释为“没有风险”。</p>
     */
    @GetMapping("/report")
    public ObservationReport report(
            @RequestParam(required = false) String sceneId,
            @RequestParam(defaultValue = "100") int limit,
            @RequestHeader(value = TOKEN_HEADER, required = false)
            String token) {
        securityManager.requirePermission(
                securityManager.authenticate(token),
                AdminPermission.OBSERVATION_REPORT_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and 1000");
        }
        return reportService.report(
                new ObservationReportQuery(sceneId, limit),
                System.currentTimeMillis());
    }

    /**
     * 查询观测趋势。
     *
     * <p>默认查询最近 24 小时、5 分钟一个桶。返回值中的 dataComplete
     * 为 false 时，只能说明趋势证据不完整，不能说明风险指标为零。</p>
     */
    @GetMapping("/trend")
    public ObservationTrendReport trend(
            @RequestParam(required = false) String sceneId,
            @RequestParam(required = false) Long fromMillis,
            @RequestParam(required = false) Long toMillis,
            @RequestParam(defaultValue = "300000") long bucketMillis,
            @RequestParam(defaultValue = "1000") int limit,
            @RequestHeader(value = TOKEN_HEADER, required = false)
            String token) {
        securityManager.requirePermission(
                securityManager.authenticate(token),
                AdminPermission.OBSERVATION_TREND_READ);
        long now = System.currentTimeMillis();
        long to = toMillis == null ? now : toMillis.longValue();
        long from = fromMillis == null
                ? to - 24L * 60L * 60L * 1000L : fromMillis.longValue();
        if (bucketMillis <= 0L) {
            throw new IllegalArgumentException("bucketMillis must be positive");
        }
        if (limit <= 0 || limit > 10000) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and 10000");
        }
        return trendService.trend(sceneId, from, to, bucketMillis, limit);
    }

    /**
     * 手动触发一次告警评估。
     *
     * <p>执行流程：认证 -> 写 SUBMITTED 审计 -> 生成当前报表 -> 评估
     * 阈值 -> 创建 / 复用事件 -> 写 SUCCESS 审计。该接口不会执行冻结、
     * 恢复或 epoch 提升。</p>
     */
    @PostMapping("/alerts/evaluate")
    public AdminOperationResponse<List<AdminIncidentRecord>> evaluateAlerts(
            @RequestParam(required = false) String sceneId,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam String reason,
            @RequestHeader(value = TOKEN_HEADER, required = false)
            String token) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal,
                AdminPermission.OBSERVATION_ALERT_EVALUATE);
        if (alertService == null) {
            throw new AdminObservationAlertUnavailableException(
                    "observation alert evaluation requires the incident center");
        }
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and 1000");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("reason must not be blank");
        }

        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(operationId,
                "OBSERVATION_ALERT_EVALUATE", sceneId, null,
                principal.getUserId(), principal.getSourceType(), reason,
                AdminAuditStatus.SUBMITTED, System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            ObservationReport report = reportService.report(
                    new ObservationReportQuery(sceneId, limit),
                    System.currentTimeMillis());
            List<AdminIncidentRecord> incidents =
                    alertService.evaluate(report, System.currentTimeMillis());
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.SUCCESS, System.currentTimeMillis(),
                    "evaluated " + incidents.size() + " observation alerts"));
            return new AdminOperationResponse<List<AdminIncidentRecord>>(
                    operationId, "SUCCESS", incidents);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.FAILED, System.currentTimeMillis(),
                    ex.getMessage()));
            throw ex;
        }
    }

    /**
     * 手动外发一个已存在的观测告警事件。
     *
     * <p>执行流程：认证 -> 校验 OBSERVATION_ALERT_NOTIFY -> 读取事件 ->
     * 写 SUBMITTED 审计 -> 遍历满足级别阈值的 Webhook 通道 -> 写
     * SUCCESS / FAILED 审计。通道失败不会把整个请求改成失败，响应中
     * 会逐通道给出结果；这样一次部分通道故障不会掩盖事件已创建。</p>
     */
    @PostMapping("/alerts/{eventId}/notify")
    public AdminOperationResponse<ObservationAlertNotificationResult> notifyAlert(
            @PathVariable String eventId,
            @RequestParam String reason,
            @RequestHeader(value = TOKEN_HEADER, required = false)
            String token) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal,
                AdminPermission.OBSERVATION_ALERT_NOTIFY);
        if (incidentService == null) {
            throw new AdminObservationNotificationUnavailableException(
                    "observation alert notification requires the incident center");
        }
        if (notificationService == null) {
            throw new AdminObservationNotificationUnavailableException(
                    "observation alert notification requires an enabled "
                            + "alert-notification configuration");
        }
        if (eventId == null || eventId.trim().isEmpty()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (reason == null || reason.trim().isEmpty()) {
            throw new IllegalArgumentException("reason must not be blank");
        }

        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(operationId,
                "OBSERVATION_ALERT_NOTIFY", null, null,
                principal.getUserId(), principal.getSourceType(), reason,
                AdminAuditStatus.SUBMITTED, System.currentTimeMillis(),
                "eventId=" + eventId);
        auditRecorder.record(submitted);
        try {
            AdminIncidentRecord incident = incidentService.get(eventId);
            if (incident == null) {
                // 事件中心返回 null 表示 eventId 不存在。这里必须显式转换为
                // 404；如果把 null 继续传给通知服务，只会得到参数异常(400)，
                // 值班无法区分“事件不存在”和“请求格式错误”。
                throw new AegisIdException("incident not found: " + eventId);
            }
            ObservationAlertNotificationResult result =
                    notificationService.notify(incident);
            AdminAuditStatus auditStatus = result.getFailureCount() == 0
                    ? AdminAuditStatus.SUCCESS : AdminAuditStatus.FAILED;
            auditRecorder.record(submitted.withStatus(
                    auditStatus, System.currentTimeMillis(),
                    "notified event " + eventId + ", success="
                            + result.getSuccessCount() + ", failure="
                            + result.getFailureCount()));
            return new AdminOperationResponse<ObservationAlertNotificationResult>(
                    operationId, "SUCCESS", result);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.FAILED, System.currentTimeMillis(),
                    ex.getMessage()));
            throw ex;
        }
    }
}
