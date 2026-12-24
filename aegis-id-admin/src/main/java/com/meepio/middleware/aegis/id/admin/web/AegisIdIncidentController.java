package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.AdminOperationResponse;
import com.meepio.middleware.aegis.id.admin.api.IncidentStatusRequest;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentQuery;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentStatus;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdException;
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
 * 管理事件 HTTP API。
 *
 * <p>事件 API 只承担“证据入口和事件状态推进”，不执行槽恢复、epoch 提升或
 * DB_ONLY 切换。推荐动作只展示建议；真正的高危动作必须继续走已有审批和
 * 执行接口，避免事件中心变成第二个绕过审批的控制入口。</p>
 */
@RestController
@RequestMapping("/api/incidents")
public final class AegisIdIncidentController {

    /** 与主管理控制器一致的 Token 请求头，便于 SDK 和网关复用同一配置。 */
    public static final String TOKEN_HEADER = "X-Aegis-Admin-Token";

    /** 事件服务。 */
    private final AdminIncidentService incidentService;

    /** 服务端安全管理器，负责认证和权限判断。 */
    private final AdminSecurityManager securityManager;

    /** 管理操作审计，记录事件接手与关闭。 */
    private final AdminAuditRecorder auditRecorder;

    public AegisIdIncidentController(AdminIncidentService incidentService,
                                     AdminSecurityManager securityManager,
                                     AdminAuditRecorder auditRecorder) {
        if (incidentService == null) {
            throw new IllegalArgumentException("incidentService must not be null");
        }
        if (securityManager == null) {
            throw new IllegalArgumentException("securityManager must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException("auditRecorder must not be null");
        }
        this.incidentService = incidentService;
        this.securityManager = securityManager;
        this.auditRecorder = auditRecorder;
    }

    /**
     * 查询事件列表。
     *
     * <p>执行流程：认证 -> 检查 INCIDENT_READ -> 校验过滤参数 -> 查询。
     * 列表只返回事件快照，不推导槽状态；恢复决策必须先读取事件详情和
     * 实时权威状态。</p>
     */
    @GetMapping
    public List<AdminIncidentRecord> list(
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String sceneId,
            @RequestParam(required = false) Integer slotId,
            @RequestParam(required = false) AdminIncidentStatus status,
            @RequestParam(required = false) AdminIncidentSeverity severity,
            @RequestParam(required = false) String sourceType,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.INCIDENT_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        if (slotId != null && (slotId < 0 || slotId > 255)) {
            throw new IllegalArgumentException("slotId must be between 0 and 255");
        }
        return incidentService.list(new AdminIncidentQuery(limit, sceneId,
                slotId, status, severity, sourceType));
    }

    /** 查询单个事件；不存在时统一映射 404。 */
    @GetMapping("/{eventId}")
    public AdminIncidentRecord get(
            @PathVariable String eventId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.INCIDENT_READ);
        AdminIncidentRecord record = incidentService.get(eventId);
        if (record == null) {
            throw new AegisIdException("incident not found: " + eventId);
        }
        return record;
    }

    /**
     * 值班接手事件。
     *
     * <p>接手是 OPEN -> PROCESSING 的证据动作，不会改变任何发号权威状态。
 * 请求 reason 必须包含工单号或值班上下文，审计中能还原处理人。</p>
     */
    @PostMapping("/{eventId}/acknowledge")
    public AdminOperationResponse<AdminIncidentRecord> acknowledge(
            @PathVariable String eventId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody IncidentStatusRequest request) {
        final AdminPrincipal principal = authenticate(token,
                AdminPermission.INCIDENT_ACK);
        request.validate();
        final AdminIncidentRecord target = requireIncident(eventId);
        return execute("INCIDENT_ACKNOWLEDGE", target, request, principal,
                new IncidentAction() {
                    @Override
                    public AdminIncidentRecord run() {
                        return incidentService.acknowledge(eventId,
                                System.currentTimeMillis());
                    }
                });
    }

    /**
     * 关闭事件。
     *
     * <p>关闭是终态，但不是恢复动作。调用方必须先完成根因处理、审批单
     * 和业务补偿，并在 reason 中说明这些证据；事件关闭不会自动恢复槽。</p>
     */
    @PostMapping("/{eventId}/close")
    public AdminOperationResponse<AdminIncidentRecord> close(
            @PathVariable String eventId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody IncidentStatusRequest request) {
        final AdminPrincipal principal = authenticate(token,
                AdminPermission.INCIDENT_RESOLVE);
        request.validate();
        final AdminIncidentRecord target = requireIncident(eventId);
        return execute("INCIDENT_CLOSE", target, request, principal,
                new IncidentAction() {
                    @Override
                    public AdminIncidentRecord run() {
                        return incidentService.close(eventId,
                                System.currentTimeMillis());
                    }
                });
    }

    private AdminPrincipal authenticate(String token,
            AdminPermission permission) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal, permission);
        return principal;
    }

    private AdminIncidentRecord requireIncident(String eventId) {
        AdminIncidentRecord record = incidentService.get(eventId);
        if (record == null) {
            throw new AegisIdException("incident not found: " + eventId);
        }
        return record;
    }

    /**
     * 统一包装接手 / 关闭操作审计。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>生成 operationId 并写 SUBMITTED；</li>
     *   <li>执行事件状态 CAS；</li>
     *   <li>成功写 SUCCESS；</li>
     *   <li>失败写 FAILED 并抛出原异常，由统一异常映射器返回 HTTP 状态。</li>
     * </ol>
     */
    private AdminOperationResponse<AdminIncidentRecord> execute(
            String operationType, AdminIncidentRecord target,
            IncidentStatusRequest request, AdminPrincipal principal,
            IncidentAction action) {
        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(
                operationId, operationType, target.getSceneId(),
                Integer.valueOf(target.getSlotId()), principal.getUserId(),
                principal.getSourceType(), request.getReason(),
                AdminAuditStatus.SUBMITTED, System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            AdminIncidentRecord result = action.run();
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.SUCCESS,
                    System.currentTimeMillis(), "incident "
                            + result.getEventId() + " " + result.getStatus()));
            return new AdminOperationResponse<AdminIncidentRecord>(
                    operationId, "SUCCESS", result);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.FAILED,
                    System.currentTimeMillis(), ex.getMessage()));
            throw ex;
        }
    }

    /** 内部动作回调，隔离审计包装与事件状态推进逻辑。 */
    private interface IncidentAction {
        AdminIncidentRecord run();
    }
}
