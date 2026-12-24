package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.observation.ObservationReport;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportQuery;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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

    /** 服务端安全管理器，负责认证和权限判断。 */
    private final AdminSecurityManager securityManager;

    public AegisIdObservationController(
            ObservationReportService reportService,
            AdminSecurityManager securityManager) {
        if (reportService == null) {
            throw new IllegalArgumentException(
                    "reportService must not be null");
        }
        if (securityManager == null) {
            throw new IllegalArgumentException(
                    "securityManager must not be null");
        }
        this.reportService = reportService;
        this.securityManager = securityManager;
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
}
