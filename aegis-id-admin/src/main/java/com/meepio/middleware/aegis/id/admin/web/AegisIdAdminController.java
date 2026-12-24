package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.AdminOperationRequest;
import com.meepio.middleware.aegis.id.admin.api.AdminOperationResponse;
import com.meepio.middleware.aegis.id.admin.api.ApprovalCancelRequest;
import com.meepio.middleware.aegis.id.admin.api.ApprovalDecisionRequest;
import com.meepio.middleware.aegis.id.admin.api.AuditExportRequest;
import com.meepio.middleware.aegis.id.admin.api.BusinessReconcileRequest;
import com.meepio.middleware.aegis.id.admin.api.CloseSceneRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateApprovalRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateSceneRequest;
import com.meepio.middleware.aegis.id.admin.api.CreateSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.FreezeSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.PromoteDbOnlyRequest;
import com.meepio.middleware.aegis.id.admin.api.RecoverDbOnlyRequest;
import com.meepio.middleware.aegis.id.admin.api.ReconcileRequest;
import com.meepio.middleware.aegis.id.admin.api.ResumeSlotRequest;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditExportResult;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditExporter;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalQuery;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalRecord;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalStatus;
import com.meepio.middleware.aegis.id.admin.approval.InMemoryAdminApprovalStore;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.security.AdminPermission;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionRecord;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.SegmentReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReconciler;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReport;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.UUID;

/**
 * Aegis ID 最小管理控制面 API。
 *
 * <p>该控制面只暴露已经实现且语义明确的动作。所有请求都会先认证主体并
 * 检查能力权限；写操作再校验请求字段、写入 SUBMITTED 审计，然后调用
 * {@link AegisIdService}，最后写入 SUCCESS / FAILED 审计。</p>
 *
 * <p>安全说明：默认实现把 {@code X-Aegis-Admin-Token} 解释为本地静态 Token；
 * 宿主应用可提供自定义 {@link AdminSecurityManager}，把同一请求头解释为
 * SSO ticket、会话 ID 或公司网关注入的凭据。权限按能力点判断，可信操作人
 * 来自服务端认证主体，不能由请求体伪造。该 API 仍应部署在受控管理域。</p>
 */
@RestController
@RequestMapping("/api")
public final class AegisIdAdminController {

    /** 管理鉴权请求头。 */
    public static final String TOKEN_HEADER = "X-Aegis-Admin-Token";

    /** 发号服务：控制面动作和查询的统一入口。 */
    private final AegisIdService service;

    /**
     * 只读对账器。
     *
     * <p>可为 null：MEMORY 后端没有 Redis allocator，无法对账。此时调用
     * 对账端点返回 503，而不是伪造一份 healthy 报告。</p>
     */
    private final SegmentReconciler reconciler;

    /**
     * 对账执行记录存储。
     *
     * <p>可为 null：兼容旧装配路径。为 null 时手动对账仍返回报告，但不保留
     * 历史；新装配由 AutoConfiguration 注入默认内存实现。</p>
     */
    private final ReconciliationReportStore reportStore;

    /** 安全管理器：负责凭据认证和能力授权。 */
    private final AdminSecurityManager securityManager;

    /** 控制操作审计。 */
    private final AdminAuditRecorder auditRecorder;

    /** 审计导出器：从审计存储读取记录并生成 CSV。 */
    private final AdminAuditExporter auditExporter;

    /**
     * 内置审批服务。
     *
     * <p>高危动作必须在执行前消费一张 APPROVED 审批单。审批人与发起人
     * 分离、审批单一次性消费，是控制面双人复核的核心防线。</p>
     */
    private final AdminApprovalService approvalService;

    /**
     * 严格连号独立服务。
     *
     * <p>可为 null：MEMORY 后端不装配严格连号服务。此时严格序列查询返回
     * 503，而不是返回一个看似正常的空状态。</p>
     */
    private final StrictContiguousIdService strictContiguousIdService;

    /**
     * 业务 ID 采样对账器。
     *
     * <p>可为 null：该能力依赖宿主提供 {@code BusinessIdSampleReader}，
     * 平台默认不知道业务表结构。为 null 时业务对账端点返回 503，而不是
     * 返回一个没有采样的假健康报告。</p>
     */
    private final BusinessIdSampleReconciler businessIdSampleReconciler;

    /**
     * 业务 ID 抽样对账报告存储。
     *
     * <p>可为 null：旧装配路径没有报告存储时，手动业务对账仍能执行并返回
     * 报告，但不会保留历史。新自动装配会优先注入 MyBatis 持久化实现；
     * 缺少 DB 基础设施时退回内存实现，仅用于本地演示。</p>
     */
    private final BusinessIdSampleReportStore businessReportStore;

    public AegisIdAdminController(AegisIdService service, SegmentReconciler reconciler,
                                  AdminTokenVerifier tokenVerifier,
                                  AdminAuditRecorder auditRecorder) {
        this(service, reconciler, null,
                new StaticTokenAdminSecurityManager(tokenVerifier,
                        "local-admin", "Local Admin", AdminRole.ADMIN,
                        "LOCAL_TOKEN"),
                auditRecorder);
    }

    /**
     * 创建带对账记录存储的控制器。
     *
     * @param service 发号服务
     * @param reconciler 只读对账器，可为 null
     * @param reportStore 对账执行记录存储，可为 null
     * @param tokenVerifier Token 校验器，将被包装为默认本地安全管理器
     * @param auditRecorder 操作审计
     */
    public AegisIdAdminController(AegisIdService service, SegmentReconciler reconciler,
                                  ReconciliationReportStore reportStore,
                                  AdminTokenVerifier tokenVerifier,
                                  AdminAuditRecorder auditRecorder) {
        this(service, reconciler, reportStore,
                new StaticTokenAdminSecurityManager(tokenVerifier,
                        "local-admin", "Local Admin", AdminRole.ADMIN,
                        "LOCAL_TOKEN"),
                auditRecorder);
    }

    /**
     * 创建带安全管理器的控制器。
     *
     * <p>这是新装配路径。安全管理器可以来自本地静态 Token，也可以来自
     * 宿主应用的 SSO / RBAC 适配层。</p>
     *
     * @param service 发号服务
     * @param reconciler 只读对账器，可为 null
     * @param reportStore 对账执行记录存储，可为 null
     * @param securityManager 安全管理器，负责认证和授权
     * @param auditRecorder 操作审计
     */
    public AegisIdAdminController(AegisIdService service, SegmentReconciler reconciler,
                                  ReconciliationReportStore reportStore,
                                  AdminSecurityManager securityManager,
                                  AdminAuditRecorder auditRecorder) {
        this(service, reconciler, reportStore, securityManager, null, auditRecorder);
    }

    /**
     * 创建带安全管理器和严格连号服务的控制器。
     *
     * <p>strictContiguousIdService 允许为空，用于兼容只提供通用号段链路的
     * 运行模式；严格序列查询会在该服务缺失时显式返回 503。</p>
     *
     * @param service 发号服务
     * @param reconciler 只读对账器，可为 null
     * @param reportStore 对账执行记录存储，可为 null
     * @param securityManager 安全管理器，负责认证和授权
     * @param strictContiguousIdService 严格连号独立服务，可为 null
     * @param auditRecorder 操作审计
     */
    public AegisIdAdminController(AegisIdService service,
                                  SegmentReconciler reconciler,
                                  ReconciliationReportStore reportStore,
                                  AdminSecurityManager securityManager,
                                  StrictContiguousIdService strictContiguousIdService,
                                  AdminAuditRecorder auditRecorder) {
        this(service, reconciler, reportStore, securityManager,
                strictContiguousIdService, null, auditRecorder);
    }

    /**
     * 创建完整控制面控制器。
     *
     * <p>这是当前推荐的装配入口。可选组件允许为空，但对应端点必须显式
     * 返回 503，让“能力未装配”在调用时可见，而不是启动时阻断宿主应用。</p>
     *
     * @param service 发号服务
     * @param reconciler 单槽只读对账器，可为 null
     * @param reportStore 单槽对账报告存储，可为 null
     * @param securityManager 安全管理器，负责认证和授权
     * @param strictContiguousIdService 严格连号独立服务，可为 null
     * @param businessIdSampleReconciler 业务 ID 采样对账器，可为 null
     * @param auditRecorder 控制操作审计
     */
    public AegisIdAdminController(AegisIdService service,
                                  SegmentReconciler reconciler,
                                  ReconciliationReportStore reportStore,
                                  AdminSecurityManager securityManager,
                                  StrictContiguousIdService strictContiguousIdService,
                                  BusinessIdSampleReconciler businessIdSampleReconciler,
                                  AdminAuditRecorder auditRecorder) {
        this(service, reconciler, reportStore, securityManager,
                strictContiguousIdService, businessIdSampleReconciler,
                new AdminApprovalService(new InMemoryAdminApprovalStore(1000)),
                auditRecorder);
    }

    /**
     * 创建带内置审批服务的完整控制器。
     *
     * <p>这是生产推荐装配入口。审批服务必须有持久化存储；如果宿主尚未
     * 提供 MyBatis 基础设施，自动装配会退回内存实现，仅适合演示环境。</p>
     *
     * @param service 发号服务
     * @param reconciler 单槽只读对账器，可为 null
     * @param reportStore 对账执行记录存储，可为 null
     * @param securityManager 安全管理器
     * @param strictContiguousIdService 严格连号独立服务，可为 null
     * @param businessIdSampleReconciler 业务 ID 采样对账器，可为 null
     * @param approvalService 内置审批服务，不可为 null
     * @param auditRecorder 控制操作审计
     */
    public AegisIdAdminController(AegisIdService service,
                                  SegmentReconciler reconciler,
                                  ReconciliationReportStore reportStore,
                                  AdminSecurityManager securityManager,
                                  StrictContiguousIdService strictContiguousIdService,
                                  BusinessIdSampleReconciler businessIdSampleReconciler,
                                  AdminApprovalService approvalService,
                                  AdminAuditRecorder auditRecorder) {
        this(service, reconciler, reportStore, securityManager,
                strictContiguousIdService, businessIdSampleReconciler,
                null, approvalService, auditRecorder);
    }

    /**
     * 创建带审批服务和业务对账报告存储的完整控制器。
     *
     * <p>这是当前生产装配入口。业务对账报告属于事后审计证据，不参与
     * 发号权威状态；存储失败时本次管理操作会失败，避免“接口返回成功但
     * 历史报告丢失”的不可解释状态。</p>
     *
     * @param service 发号服务
     * @param reconciler 单槽只读对账器，可为 null
     * @param reportStore 单槽对账报告存储，可为 null
     * @param securityManager 安全管理器
     * @param strictContiguousIdService 严格连号独立服务，可为 null
     * @param businessIdSampleReconciler 业务 ID 采样对账器，可为 null
     * @param businessReportStore 业务 ID 采样对账报告存储，可为 null
     * @param approvalService 内置审批服务，不可为 null
     * @param auditRecorder 控制操作审计
     */
    public AegisIdAdminController(AegisIdService service,
                                  SegmentReconciler reconciler,
                                  ReconciliationReportStore reportStore,
                                  AdminSecurityManager securityManager,
                                  StrictContiguousIdService strictContiguousIdService,
                                  BusinessIdSampleReconciler businessIdSampleReconciler,
                                  BusinessIdSampleReportStore businessReportStore,
                                  AdminApprovalService approvalService,
                                  AdminAuditRecorder auditRecorder) {
        if (service == null) {
            throw new IllegalArgumentException("service must not be null");
        }
        if (securityManager == null) {
            throw new IllegalArgumentException("securityManager must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException("auditRecorder must not be null");
        }
        if (approvalService == null) {
            throw new IllegalArgumentException("approvalService must not be null");
        }
        this.service = service;
        this.reconciler = reconciler;
        this.reportStore = reportStore;
        this.securityManager = securityManager;
        this.auditRecorder = auditRecorder;
        this.auditExporter = new AdminAuditExporter(auditRecorder);
        this.approvalService = approvalService;
        this.strictContiguousIdService = strictContiguousIdService;
        this.businessIdSampleReconciler = businessIdSampleReconciler;
        this.businessReportStore = businessReportStore;
    }

    /**
     * 创建内置审批申请。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证并检查 APPROVAL_REQUEST；</li>
     *   <li>校验操作类型、场景和槽；</li>
     *   <li>读取目标权威状态或记录目标契约快照；</li>
     *   <li>写入 PENDING 审批单并记录管理审计。</li>
     * </ol>
     */
    @PostMapping("/approvals")
    public AdminOperationResponse<AdminApprovalRecord> createApproval(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CreateApprovalRequest request) {
        final AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.APPROVAL_REQUEST, request.getSceneId(),
                request.getSlotId(), request);
        request.validate();
        final String targetSnapshot = buildTargetSnapshot(request);
        return execute("APPROVAL_SUBMIT", request.getSceneId(),
                request.getSlotId(), request, principal,
                new AdminAction<AdminApprovalRecord>() {
                    @Override
                    public AdminApprovalRecord run() {
                        return approvalService.submit(request, principal,
                                targetSnapshot, System.currentTimeMillis());
                    }
                });
    }

    /**
     * 审批通过。
     *
     * <p>审批人来自服务端认证主体，且不能与发起人相同。审批通过只表示
     * 允许发起人执行一次对应高危操作，不改变任何发号权威状态。</p>
     */
    @PostMapping("/approvals/{approvalId}/approve")
    public AdminOperationResponse<AdminApprovalRecord> approve(
            @PathVariable String approvalId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody ApprovalDecisionRequest request) {
        final AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.APPROVAL_DECIDE, null, null, request);
        request.validate();
        AdminApprovalRecord target = approvalService.get(approvalId);
        return execute("APPROVAL_APPROVE", target.getSceneId(),
                target.getSlotId(), request, principal,
                new AdminAction<AdminApprovalRecord>() {
                    @Override
                    public AdminApprovalRecord run() {
                        return approvalService.approve(approvalId, principal,
                                request.getDecisionReason(),
                                System.currentTimeMillis());
                    }
                });
    }

    /**
     * 审批拒绝。
     *
     * <p>拒绝是终态。同一审批单不能重新变为 PENDING；如需继续执行，
     * 发起人必须基于最新权威状态重新提交申请。</p>
     */
    @PostMapping("/approvals/{approvalId}/reject")
    public AdminOperationResponse<AdminApprovalRecord> reject(
            @PathVariable String approvalId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody ApprovalDecisionRequest request) {
        final AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.APPROVAL_DECIDE, null, null, request);
        request.validate();
        AdminApprovalRecord target = approvalService.get(approvalId);
        return execute("APPROVAL_REJECT", target.getSceneId(),
                target.getSlotId(), request, principal,
                new AdminAction<AdminApprovalRecord>() {
                    @Override
                    public AdminApprovalRecord run() {
                        return approvalService.reject(approvalId, principal,
                                request.getDecisionReason(),
                                System.currentTimeMillis());
                    }
                });
    }

    /**
     * 发起人撤销 PENDING 审批单。
     *
     * <p>已审批、已拒绝或已消费的审批单是不可回退的历史证据，不能撤销。
     * 该限制保证审计链不会出现状态回退。</p>
     */
    @PostMapping("/approvals/{approvalId}/cancel")
    public AdminOperationResponse<AdminApprovalRecord> cancelApproval(
            @PathVariable String approvalId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody ApprovalCancelRequest request) {
        final AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.APPROVAL_REQUEST, null, null, request);
        request.validate();
        AdminApprovalRecord target = approvalService.get(approvalId);
        return execute("APPROVAL_CANCEL", target.getSceneId(),
                target.getSlotId(), request, principal,
                new AdminAction<AdminApprovalRecord>() {
                    @Override
                    public AdminApprovalRecord run() {
                        return approvalService.cancel(approvalId, principal,
                                request.getCancelReason(),
                                System.currentTimeMillis());
                    }
                });
    }

    /** 查询单张审批单。不存在时返回 400 语义的 INVALID_ARGUMENT。 */
    @GetMapping("/approvals/{approvalId}")
    public AdminApprovalRecord getApproval(
            @PathVariable String approvalId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.APPROVAL_READ);
        return approvalService.get(approvalId);
    }

    /**
     * 查询审批列表。
     *
     * <p>支持 scene、slot、operationType、status 和 requester 过滤，按创建
     * 时间倒序返回。列表仅用于审批待办和审计展示，不推导权威发号状态。</p>
     */
    @GetMapping("/approvals")
    public List<AdminApprovalRecord> listApprovals(
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String sceneId,
            @RequestParam(required = false) Integer slotId,
            @RequestParam(required = false) String operationType,
            @RequestParam(required = false) AdminApprovalStatus status,
            @RequestParam(required = false) String requesterId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.APPROVAL_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        if (slotId != null && (slotId < 0 || slotId > 255)) {
            throw new IllegalArgumentException("slotId must be between 0 and 255");
        }
        return approvalService.list(new AdminApprovalQuery(limit, sceneId,
                slotId, operationType, status, requesterId));
    }

    /**
     * 生成审批目标快照。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>若申请显式提供快照，优先保留该证据；</li>
     *   <li>CREATE_SCENE 尚无权威状态，记录目标场景 ID 和“契约需与执行请求一致”；</li>
     *   <li>其他操作从 DB 权威层读取 scene / slot 当前状态；</li>
     *   <li>快照只作决策证据，执行时仍以实时权威状态和 CAS 为准。</li>
     * </ol>
     */
    private String buildTargetSnapshot(CreateApprovalRequest request) {
        if (request.getTargetSnapshot() != null
                && !request.getTargetSnapshot().trim().isEmpty()) {
            return request.getTargetSnapshot().trim();
        }
        if ("CREATE_SCENE".equals(request.getOperationType())) {
            return "target contract: sceneId=" + request.getSceneId()
                    + "; execute request must use the frozen mode/layout contract";
        }
        Scene scene = requireFound(service.getScene(request.getSceneId()),
                "scene", request.getSceneId());
        StringBuilder snapshot = new StringBuilder();
        snapshot.append("sceneId=").append(scene.getSceneId())
                .append(",mode=").append(scene.getMode())
                .append(",layout=").append(scene.getLayout())
                .append(",status=").append(scene.getStatus())
                .append(",ownerApp=").append(scene.getOwnerApp());
        if (request.getSlotId() != null) {
            SlotState slot = requireFound(
                    service.getSlotState(request.getSceneId(), request.getSlotId()),
                    "slot", request.getSceneId() + "/" + request.getSlotId());
            snapshot.append(";slotId=").append(slot.getSlotId())
                    .append(",epoch=").append(slot.getEpoch())
                    .append(",routeVersion=").append(slot.getRouteVersion())
                    .append(",runtimeState=").append(slot.getRuntimeState())
                    .append(",currentSeq=").append(slot.getCurrentSeq())
                    .append(",authorizedEnd=").append(slot.getAuthorizedEnd())
                    .append(",owner=").append(slot.getOwner())
                    .append(",version=").append(slot.getVersion());
        }
        return snapshot.toString();
    }

    /**
     * 高危动作执行前一次性消费审批单。
     *
     * <p>该校验在 SUBMITTED 审计之后、底层权威动作之前执行：</p>
     * <ol>
     *   <li>校验当前执行人就是审批发起人；</li>
     *   <li>校验操作类型、sceneId 和 slotId 完全匹配；</li>
     *   <li>要求审批状态是 APPROVED；</li>
     *   <li>CAS 推进 APPROVED -> CONSUMED，防止并发复用；</li>
     *   <li>只有消费成功才继续执行底层动作。</li>
     * </ol>
     */
    private void consumeApproval(String approvalId, String operationType,
                                 String sceneId, Integer slotId,
                                 AdminPrincipal principal) {
        approvalService.consume(approvalId, operationType, sceneId, slotId,
                principal, System.currentTimeMillis());
    }

    /**
     * 查询场景契约。
     *
     * <p>返回 mode、layout、initialLocalSeq、ownerApp 和状态。契约字段创建后
     * 不可修改，任何“换模式”的需求都应新建场景。</p>
     */
    @GetMapping("/scenes/{sceneId}")
    public Scene getScene(@PathVariable String sceneId,
                          @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.SCENE_READ);
        return requireFound(service.getScene(sceneId), "scene", sceneId);
    }

    /**
     * 分页查询场景列表。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证并检查 SCENE_READ；</li>
     *   <li>构造 SceneQuery 并校验 limit / offset；</li>
     *   <li>调用权威层按 mode / status / ownerApp 过滤；</li>
     *   <li>返回当前页场景契约。</li>
     * </ol>
     *
     * <p>该接口不返回总数，避免每次页面渲染都执行 COUNT 扫描；
     * UI 可以通过下一页是否有数据判断是否继续分页。</p>
     */
    @GetMapping("/scenes")
    public List<Scene> listScenes(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) IdMode mode,
            @RequestParam(required = false) SceneStatus status,
            @RequestParam(required = false) String ownerApp,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.SCENE_READ);
        return service.listScenes(new SceneQuery(limit, offset, mode, status, ownerApp));
    }

    /**
     * 查询场景下全部槽状态。
     *
     * <p>按 slotId 升序返回 epoch、routeVersion、authorizedEnd、运行状态和
     * owner。V1 场景槽上限为 256，因此暂不分页；未知场景返回 404。</p>
     */
    @GetMapping("/scenes/{sceneId}/slots")
    public List<SlotState> listSlots(@PathVariable String sceneId,
                                     @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.SLOT_READ);
        return service.listSlots(sceneId);
    }

    /**
     * 查询严格连号独立序列状态。
     *
     * <p>返回 currentSeq、maxSeq 和 ACTIVE / CLOSED。currentSeq 是下一个
     * 待发编号，不是已发边界；该查询只做可见性，不支持任何修复动作。</p>
     */
    @GetMapping("/scenes/{sceneId}/strict-sequence")
    public StrictSequenceState getStrictSequence(
            @PathVariable String sceneId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.STRICT_SEQUENCE_READ);
        if (strictContiguousIdService == null) {
            throw new AdminStrictContiguousUnavailableException(sceneId);
        }
        return strictContiguousIdService.getSequence(sceneId);
    }

    /** 查询场景下所有 DB 授权，按底层权威层返回顺序输出。 */
    @GetMapping("/scenes/{sceneId}/ranges")
    public List<RangeGrant> listRanges(@PathVariable String sceneId,
                                       @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.SCENE_READ);
        return service.listRangeGrants(sceneId);
    }

    /** 查询场景下所有 alloc 观测。观测值只用于对账，不用于回收号码。 */
    @GetMapping("/scenes/{sceneId}/allocations")
    public List<AllocObservation> listAllocations(@PathVariable String sceneId,
                                                  @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.ALLOCATION_READ);
        return service.listAllocObservations(sceneId);
    }

    /**
     * 创建场景。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证与 SCENE_WRITE 授权；</li>
     *   <li>请求字段与 confirmed 校验；</li>
     *   <li>调用 DB 权威层创建场景；</li>
     *   <li>返回场景契约并写审计。</li>
     * </ol>
     */
    @PostMapping("/scenes")
    public AdminOperationResponse<Scene> createScene(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CreateSceneRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SCENE_WRITE, request.getSceneId(), null, request);
        request.validate();
        return execute("CREATE_SCENE", request.getSceneId(), null, request, principal,
                new AdminAction<Scene>() {
                    @Override
                    public Scene run() {
                        // 场景契约创建后不可修改，执行前先一次性消费审批单。
                        consumeApproval(request.getApprovalId(), "CREATE_SCENE",
                                request.getSceneId(), null, principal);
                        return service.createScene(request.getSceneId(),
                                request.getMode(), request.getLayout(),
                                request.getInitialLocalSeq(), request.getOwnerApp());
                    }
                });
    }

    /** 创建逻辑槽。slotId 决定号码空间，创建后不能随意复用或修改。 */
    @PostMapping("/scenes/{sceneId}/slots")
    public AdminOperationResponse<SlotState> createSlot(
            @PathVariable String sceneId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CreateSlotRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SCENE_WRITE, sceneId, request.getSlotId(), request);
        request.validate();
        return execute("CREATE_SLOT", sceneId, request.getSlotId(), request, principal,
                new AdminAction<SlotState>() {
                    @Override
                    public SlotState run() {
                        return service.createSlot(sceneId, request.getSlotId(),
                                request.getEpoch(), request.getRouteVersion(),
                                request.getOwner());
                    }
                });
    }

    /** 查询槽权威状态：epoch、routeVersion、runtimeState、authorizedEnd。 */
    @GetMapping("/slots/{sceneId}/{slotId}")
    public SlotState getSlot(@PathVariable String sceneId,
                             @PathVariable int slotId,
                             @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.SLOT_READ);
        return requireFound(service.getSlotState(sceneId, slotId), "slot",
                sceneId + "/" + slotId);
    }

    /**
     * 冻结槽。
     *
     * <p>这是止血动作，API 层不做额外审批确认；但必须记录操作人与原因。
     * 冻结后底层服务应拒绝 authorize 和补段。</p>
     */
    @PostMapping("/slots/{sceneId}/{slotId}/freeze")
    public AdminOperationResponse<SlotState> freezeSlot(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody FreezeSlotRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SLOT_FREEZE, sceneId, slotId, request);
        request.validate();
        return execute("FREEZE_SLOT", sceneId, slotId, request, principal,
                new AdminAction<SlotState>() {
                    @Override
                    public SlotState run() {
                        service.freezeSlot(sceneId, slotId);
                        return service.getSlotState(sceneId, slotId);
                    }
                });
    }

    /**
     * 恢复槽。
     *
     * <p>必须确认故障根因已处理。API 要求 approved=true 且 confirmText
     * 精确匹配，避免把 FROZEN 误恢复为 NORMAL。</p>
     */
    @PostMapping("/slots/{sceneId}/{slotId}/resume")
    public AdminOperationResponse<SlotState> resumeSlot(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody ResumeSlotRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SLOT_RESUME, sceneId, slotId, request);
        request.validate();
        return execute("RESUME_SLOT", sceneId, slotId, request, principal,
                new AdminAction<SlotState>() {
                    @Override
                    public SlotState run() {
                        // 恢复 NORMAL 前先消费审批，防止误恢复重复窗口。
                        consumeApproval(request.getApprovalId(), "RESUME_SLOT",
                                sceneId, slotId, principal);
                        service.resumeSlot(sceneId, slotId);
                        return service.getSlotState(sceneId, slotId);
                    }
                });
    }

    /**
     * 提升 epoch 并进入 DB_ONLY。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>要求调用方确认旧入口已隔离；</li>
     *   <li>要求审批与精确确认文本；</li>
     *   <li>底层以 expectedEpoch 做 CAS；</li>
     *   <li>推进 safeAuthorizedEnd 并废弃旧代授权；</li>
     *   <li>返回 DB_ONLY 新代状态。</li>
     * </ol>
     */
    @PostMapping("/slots/{sceneId}/{slotId}/promote-db-only")
    public AdminOperationResponse<SlotState> promoteDbOnly(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody PromoteDbOnlyRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SLOT_PROMOTE_DB_ONLY, sceneId, slotId, request);
        request.validate();
        return execute("PROMOTE_DB_ONLY", sceneId, slotId, request, principal,
                new AdminAction<SlotState>() {
                    @Override
                    public SlotState run() {
                        // epoch 提升是不可逆高危动作，审批单只能消费一次。
                        consumeApproval(request.getApprovalId(),
                                "PROMOTE_DB_ONLY", sceneId, slotId, principal);
                        return service.promoteEpochToDbOnly(sceneId, slotId,
                                request.getExpectedEpoch(),
                                request.getSafeAuthorizedEnd(),
                                principal.getUserId(), request.getReason());
                    }
                });
    }

    /**
     * 从 DB_ONLY 受控恢复 NORMAL。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>要求新 Redis bucket 可用且旧 DB_ONLY 入口停止；</li>
     *   <li>消费 RECOVER_DB_ONLY 审批单；</li>
     *   <li>以 epoch + routeVersion 做 CAS；</li>
     *   <li>废弃当前 DB_ONLY 小批，发布新 routeVersion；</li>
     *   <li>返回 NORMAL 状态，授权边界不回退、不偏移。</li>
     * </ol>
     */
    @PostMapping("/slots/{sceneId}/{slotId}/recover-db-only")
    public AdminOperationResponse<SlotState> recoverDbOnly(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody RecoverDbOnlyRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SLOT_RECOVER_DB_ONLY, sceneId, slotId, request);
        request.validate();
        return execute("RECOVER_DB_ONLY", sceneId, slotId, request, principal,
                new AdminAction<SlotState>() {
                    @Override
                    public SlotState run() {
                        consumeApproval(request.getApprovalId(),
                                "RECOVER_DB_ONLY", sceneId, slotId, principal);
                        return service.resumeSlotFromDbOnly(sceneId, slotId,
                                request.getExpectedEpoch(),
                                request.getExpectedRouteVersion(),
                                request.getNewRedisBucket(),
                                principal.getUserId(), request.getReason());
                    }
                });
    }

    /**
     * 关闭场景。
     *
     * <p>CLOSED 是只读终态。关闭后不释放号码空间，也不允许重新打开。</p>
     */
    @PostMapping("/scenes/{sceneId}/close")
    public AdminOperationResponse<Scene> closeScene(
            @PathVariable String sceneId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CloseSceneRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.SCENE_WRITE, sceneId, null, request);
        request.validate();
        return execute("CLOSE_SCENE", sceneId, null, request, principal,
                new AdminAction<Scene>() {
                    @Override
                    public Scene run() {
                        // 关闭场景是终态，执行前消费审批并保留决策证据。
                        consumeApproval(request.getApprovalId(), "CLOSE_SCENE",
                                sceneId, null, principal);
                        service.closeScene(sceneId);
                        return service.getScene(sceneId);
                    }
                });
    }

    /** 按 rangeId 查询 DB 大区间授权。 */
    @GetMapping("/ranges/{rangeId}")
    public RangeGrant getRange(@PathVariable String rangeId,
                               @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.RANGE_READ);
        return requireFound(service.getRangeGrant(rangeId), "range grant", rangeId);
    }

    /** 按 allocId 查询 Redis 小批观测。 */
    @GetMapping("/allocations/{allocId}")
    public AllocObservation getAllocation(@PathVariable String allocId,
                                          @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.ALLOCATION_READ);
        return requireFound(service.getAllocObservation(allocId), "allocation", allocId);
    }

    /**
     * 手动对账一个槽。
     *
     * <p>对账只读，不会自动冻结或恢复。报告中的 CRITICAL 应由值班根据
     * Runbook 决定是否执行 freeze / promote。</p>
     */
    @PostMapping("/reconciliations")
    public AdminOperationResponse<ReconciliationReport> reconcile(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody ReconcileRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.RECONCILIATION_EXECUTE,
                request.getSceneId(), request.getSlotId(), request);
        request.validate();
        if (reconciler == null) {
            throw new AdminReconciliationUnavailableException(
                    "SegmentReconciler is not configured for the current backend");
        }
        return execute("RECONCILE", request.getSceneId(), request.getSlotId(),
                request, principal, new AdminAction<ReconciliationReport>() {
                    @Override
                    public ReconciliationReport run() {
                        long startedAtMillis = System.currentTimeMillis();
                        ReconciliationReport report = reconciler.reconcile(
                                request.getSceneId(), request.getSlotId());
                        long finishedAtMillis = System.currentTimeMillis();
                        recordReconciliationReport(report, startedAtMillis,
                                finishedAtMillis);
                        return report;
                    }
                });
    }

    /**
     * 手动触发业务 ID 采样对账。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证并检查 RECONCILIATION_EXECUTE；</li>
     *   <li>校验 sceneId 与 sampleLimit，避免误扫业务库；</li>
     *   <li>检查宿主是否提供 BusinessIdSampleReader；未提供时返回 503；</li>
     *   <li>读取业务样本并逐条解释 slot、sequence、range、alloc 状态；</li>
     *   <li>返回结构化报告；装配了报告存储时同步落库；</li>
     *   <li>写管理审计。</li>
     * </ol>
     *
     * <p>该操作保持只读。即使报告存在 CRITICAL，平台也不会自动冻结槽或
     * 提升 epoch；这些是更高风险的控制面动作，必须由值班另行确认执行。</p>
     */
    @PostMapping("/business-reconciliations")
    public AdminOperationResponse<BusinessIdSampleReport> reconcileBusinessSamples(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody BusinessReconcileRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.RECONCILIATION_EXECUTE,
                request.getSceneId(), null, request);
        request.validate();
        if (businessIdSampleReconciler == null) {
            throw new AdminReconciliationUnavailableException(
                    "BusinessIdSampleReconciler is not configured; "
                    + "provide a BusinessIdSampleReader bean");
        }
        return execute("BUSINESS_RECONCILE", request.getSceneId(), null,
                request, principal, new AdminAction<BusinessIdSampleReport>() {
                    @Override
                    public BusinessIdSampleReport run() {
                        BusinessIdSampleReport report =
                                businessIdSampleReconciler.reconcile(
                                request.getSceneId(), request.getSampleLimit());
                        // 报告先完整生成，再写入审计存储。旧构造路径没有
                        // store 时保持向后兼容：仍返回报告，但不承诺历史可查。
                        if (businessReportStore != null) {
                            businessReportStore.record(report);
                        }
                        return report;
                    }
                });
    }

    /**
     * 查询最近业务 ID 抽样对账报告。
     *
     * <p>列表只返回报告摘要，不携带差异明细，避免一次查询拉取大 JSON。
     * 返回顺序按报告生成时间倒序；sceneId 可选，用于按业务场景过滤。</p>
     */
    @GetMapping("/business-reconciliations")
    public List<BusinessIdSampleReport> listBusinessReconciliations(
            @RequestParam(value = "limit", defaultValue = "100") int limit,
            @RequestParam(value = "sceneId", required = false) String sceneId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.RECONCILIATION_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        if (businessReportStore == null) {
            throw new AdminReconciliationUnavailableException(
                    "Business report store is not configured");
        }
        return businessReportStore.list(limit, sceneId);
    }

    /** 查询单次业务 ID 抽样对账报告和差异明细。 */
    @GetMapping("/business-reconciliations/{reportId}")
    public BusinessIdSampleReport getBusinessReconciliation(
            @PathVariable String reportId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.RECONCILIATION_READ);
        if (businessReportStore == null) {
            throw new AdminReconciliationUnavailableException(
                    "Business report store is not configured");
        }
        BusinessIdSampleReport report = businessReportStore.get(reportId);
        if (report == null) {
            throw new AegisIdException(
                    "business reconciliation report not found: " + reportId);
        }
        return report;
    }

    /**
     * 查询最近对账执行记录。
     *
     * <p>查询条件全部可选。返回的是任务执行历史，不代表槽当前实时状态；
     * 实时状态仍应调用槽查询接口。</p>
     */
    @GetMapping("/reconciliations")
    public List<ReconciliationExecutionRecord> listReconciliations(
            @RequestParam(value = "limit", defaultValue = "100") int limit,
            @RequestParam(value = "sceneId", required = false) String sceneId,
            @RequestParam(value = "slotId", required = false) Integer slotId,
            @RequestParam(value = "status", required = false)
            ReconciliationExecutionStatus status,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.RECONCILIATION_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        if (slotId != null && (slotId < 0 || slotId > 255)) {
            throw new IllegalArgumentException("slotId must be between 0 and 255");
        }
        if (reportStore == null) {
            throw new AdminReconciliationUnavailableException(
                    "Reconciliation report store is not configured");
        }
        return reportStore.list(limit, sceneId, slotId, status);
    }

    /** 查询单次对账执行记录和差异明细。 */
    @GetMapping("/reconciliations/{reportId}")
    public ReconciliationExecutionRecord getReconciliation(
            @PathVariable String reportId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.RECONCILIATION_READ);
        if (reportStore == null) {
            throw new AdminReconciliationUnavailableException(
                    "Reconciliation report store is not configured");
        }
        ReconciliationExecutionRecord record = reportStore.get(reportId);
        if (record == null) {
            throw new AegisIdException(
                    "reconciliation report not found: " + reportId);
        }
        return record;
    }

    /** 查询最近管理操作审计。 */
    @GetMapping("/audits/operations")
    public List<AdminAuditRecord> listAudits(
            @RequestParam(value = "limit", defaultValue = "100") int limit,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.AUDIT_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        return auditRecorder.list(limit);
    }

    /** 查询单个管理操作审计。 */
    @GetMapping("/audits/operations/{operationId}")
    public AdminAuditRecord getAudit(@PathVariable String operationId,
                                     @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        requireAccess(token, AdminPermission.AUDIT_READ);
        AdminAuditRecord record = auditRecorder.get(operationId);
        if (record == null) {
            throw new IllegalArgumentException(
                    "admin operation not found: " + operationId);
        }
        return record;
    }

    /**
     * 导出管理操作审计。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证并校验 AUDIT_EXPORT 权限；</li>
     *   <li>校验导出条件和行数上限；</li>
     *   <li>写 SUBMITTED 审计；</li>
     *   <li>生成 UTF-8 CSV；</li>
     *   <li>写 SUCCESS / FAILED 审计并返回 CSV。</li>
     * </ol>
     *
     * <p>导出动作本身也会进入审计，operationType 固定为 AUDIT_EXPORT。
     * 成功审计的 message 只记录导出行数，不记录 CSV 内容，避免审计表被
     * 大字段放大，也避免二次泄露导出数据。</p>
     */
    @PostMapping(value = "/audits/exports", produces = "text/csv")
    public ResponseEntity<String> exportAudits(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody AuditExportRequest request) {
        AdminPrincipal principal = requireWriteAccess(token,
                AdminPermission.AUDIT_EXPORT, request.getSceneId(),
                request.getSlotId(), request);
        request.validate();

        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(
                operationId, "AUDIT_EXPORT",
                request.getSceneId(), request.getSlotId(),
                principal.getUserId(), principal.getSourceType(),
                request.getReason(), AdminAuditStatus.SUBMITTED,
                System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            AdminAuditExportResult result = auditExporter.export(request);
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.SUCCESS,
                    System.currentTimeMillis(),
                    "exported " + result.getRowCount() + " rows"));

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.valueOf("text/csv;charset=UTF-8"));
            headers.set(HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=aegis-admin-audit.csv");
            return new ResponseEntity<String>(result.getCsv(), headers, HttpStatus.OK);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.FAILED,
                    System.currentTimeMillis(), ex.getMessage()));
            throw ex;
        }
    }

    /**
     * 认证并检查读操作权限。
     *
     * <p>执行流程：安全管理器认证请求凭据 -> 返回服务端可信主体 ->
     * 校验能力权限。认证失败映射 401，权限不足映射 403。</p>
     */
    private AdminPrincipal requireAccess(String token, AdminPermission permission) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal, permission);
        return principal;
    }

    /**
     * 认证并检查写操作权限，同时记录被拒绝的高风险操作。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>认证请求凭据，得到服务端可信主体；</li>
     *   <li>检查能力权限；</li>
     *   <li>授权失败时写入 ACCESS_DENIED 审计并抛出 403 语义异常；</li>
     *   <li>授权成功后返回主体，供业务审计使用。</li>
     * </ol>
     *
     * <p>注意：这里先做授权，再校验请求字段。这样未授权调用不会暴露
     * “请求格式是否正确”等细节，也不会在权限不足时触碰底层服务。</p>
     */
    private AdminPrincipal requireWriteAccess(String token,
            AdminPermission permission, String sceneId, Integer slotId,
            AdminOperationRequest request) {
        AdminPrincipal principal = securityManager.authenticate(token);
        try {
            securityManager.requirePermission(principal, permission);
        } catch (AdminAuthorizationException ex) {
            recordAccessDenied(principal, permission, sceneId, slotId, ex);
            throw ex;
        }
        return principal;
    }

    /**
     * 记录一次授权拒绝。
     *
     * <p>operationType 使用 {@code ACCESS_DENIED:<PERMISSION>}，让审计平台
     * 能按权限点统计越权尝试。失败原因固定包含权限名，不记录请求体，避免
     * 把敏感凭据或业务数据写入审计。</p>
     */
    private void recordAccessDenied(AdminPrincipal principal,
            AdminPermission permission, String sceneId, Integer slotId,
            AdminAuthorizationException ex) {
        String reason = "authorization denied: " + permission.name();
        auditRecorder.record(new AdminAuditRecord(
                UUID.randomUUID().toString(),
                "ACCESS_DENIED:" + permission.name(),
                sceneId, slotId, principal.getUserId(),
                principal.getSourceType(), reason,
                AdminAuditStatus.FAILED, System.currentTimeMillis(),
                ex.getMessage()));
    }

    /**
     * 把底层“可能返回 null”的查询结果转换为管理 API 的 404 语义。
     *
     * <p>AegisIdService 的单对象查询契约允许实现返回 null；对控制台来说，
     * 200 + null body 是未定义行为。这里统一抛出包含 “not found” 的
     * AegisIdException，由 AdminApiExceptionHandler 映射为 HTTP 404。</p>
     */
    private <T> T requireFound(T value, String resourceType, String resourceId) {
        if (value == null) {
            throw new AegisIdException(resourceType + " not found: " + resourceId);
        }
        return value;
    }

    /**
     * 保存一次手动对账执行记录。
     *
     * <p>手动对账和定时对账使用同一份记录模型，便于管理后台统一展示。
     * 该方法只保存观测结果，不改变槽状态，也不触发自动恢复。</p>
     */
    private void recordReconciliationReport(ReconciliationReport report,
            long startedAtMillis, long finishedAtMillis) {
        if (reportStore != null) {
            reportStore.record(ReconciliationExecutionRecord.success(
                    UUID.randomUUID().toString(), report,
                    startedAtMillis, finishedAtMillis));
        }
    }

    /**
     * 统一执行管理动作。
     *
     * <p>审计流程：</p>
     * <ol>
     *   <li>生成 operationId；</li>
     *   <li>写 SUBMITTED；</li>
     *   <li>执行动作；</li>
     *   <li>成功写 SUCCESS 并返回结果；</li>
     *   <li>失败写 FAILED 后原样抛出异常，由统一异常处理器映射 HTTP 状态。</li>
     * </ol>
     */
    private <T> AdminOperationResponse<T> execute(String operationType,
                                                  String sceneId, Integer slotId,
                                                  AdminOperationRequest request,
                                                  AdminPrincipal principal,
                                                  AdminAction<T> action) {
        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(operationId, operationType,
                sceneId, slotId, principal.getUserId(),
                principal.getSourceType(), request.getReason(),
                AdminAuditStatus.SUBMITTED, System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            T result = action.run();
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.SUCCESS,
                    System.currentTimeMillis(), null));
            return new AdminOperationResponse<T>(operationId, "SUCCESS", result);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.FAILED,
                    System.currentTimeMillis(), ex.getMessage()));
            throw ex;
        }
    }

    /** 内部动作回调，便于统一包装审计流程。 */
    private interface AdminAction<T> {
        T run();
    }
}
