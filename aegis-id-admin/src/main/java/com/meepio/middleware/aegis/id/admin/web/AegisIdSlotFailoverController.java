package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.AdminOperationRequest;
import com.meepio.middleware.aegis.id.admin.api.AdminOperationResponse;
import com.meepio.middleware.aegis.id.admin.api.CancelSlotFailoverRequest;
import com.meepio.middleware.aegis.id.admin.api.CollectSlotFrontierRequest;
import com.meepio.middleware.aegis.id.admin.api.IsolateSlotEntryRequest;
import com.meepio.middleware.aegis.id.admin.api.PromoteSlotFailoverRequest;
import com.meepio.middleware.aegis.id.admin.api.StartSlotFailoverRequest;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverQuery;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverService;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverSession;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverStatus;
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
 * 槽入口隔离与 DB_ONLY 切换编排 API。
 *
 * <p>该控制器把一次高危恢复拆成四个必须顺序执行的证据动作：冻结、隔离、
 * 前沿收集、审批后提升。请求体中的 approved / entryIsolated 之类字段不能
 * 证明物理状态；真正的隔离结论来自 SlotEntryIsolationManager，真正的
 * epoch 推进来自 DB CAS。</p>
 */
@RestController
@RequestMapping("/api")
public final class AegisIdSlotFailoverController {

    /** 与其他管理 API 一致的认证请求头。 */
    public static final String TOKEN_HEADER = "X-Aegis-Admin-Token";

    /** 故障切换编排服务。 */
    private final SlotFailoverService failoverService;

    /** 安全管理器。 */
    private final AdminSecurityManager securityManager;

    /** 审批服务，用于一次性消费 PROMOTE_DB_ONLY 审批单。 */
    private final AdminApprovalService approvalService;

    /** 管理操作审计。 */
    private final AdminAuditRecorder auditRecorder;

    public AegisIdSlotFailoverController(
            SlotFailoverService failoverService,
            AdminSecurityManager securityManager,
            AdminApprovalService approvalService,
            AdminAuditRecorder auditRecorder) {
        if (failoverService == null) {
            throw new IllegalArgumentException(
                    "failoverService must not be null");
        }
        if (securityManager == null) {
            throw new IllegalArgumentException(
                    "securityManager must not be null");
        }
        if (approvalService == null) {
            throw new IllegalArgumentException(
                    "approvalService must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException(
                    "auditRecorder must not be null");
        }
        this.failoverService = failoverService;
        this.securityManager = securityManager;
        this.approvalService = approvalService;
        this.auditRecorder = auditRecorder;
    }

    /**
     * 创建故障切换会话。
     *
     * <p>执行流程：认证 -> 校验编排权限 -> 校验请求 -> 冻结槽 -> 创建
     * FROZEN 会话 -> 记录 SUBMITTED/SUCCESS/FAILED 审计。</p>
     */
    @PostMapping("/slots/{sceneId}/{slotId}/failover-sessions")
    public AdminOperationResponse<SlotFailoverSession> start(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody StartSlotFailoverRequest request) {
        final AdminPrincipal principal = requireWrite(token, sceneId, slotId,
                AdminPermission.SLOT_FAILOVER_ORCHESTRATE);
        request.validate();
        return execute("SLOT_FAILOVER_START", sceneId, slotId, request,
                principal, new FailoverAction() {
                    @Override
                    public SlotFailoverSession run() {
                        return failoverService.start(sceneId, slotId,
                                request.getExpectedEpoch(), principal,
                                request.getReason());
                    }
                });
    }

    /**
     * 执行并验证旧入口隔离。
     *
     * <p>隔离失败时会话保持 FROZEN。操作员必须重新提交真实证据，不能
     * 通过再次调用直接跳到前沿收集。</p>
     */
    @PostMapping("/slot-failovers/{sessionId}/isolate")
    public AdminOperationResponse<SlotFailoverSession> isolate(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody IsolateSlotEntryRequest request) {
        final AdminPrincipal principal = requireWrite(token, null, null,
                AdminPermission.SLOT_FAILOVER_ORCHESTRATE);
        request.validate();
        final SlotFailoverSession target = requireSession(sessionId);
        return execute("SLOT_FAILOVER_ISOLATE", target.getSceneId(),
                target.getSlotId(), request, principal,
                new FailoverAction() {
                    @Override
                    public SlotFailoverSession run() {
                        return failoverService.isolate(sessionId,
                                request.getEvidence(),
                                request.getConfirmedFrontier());
                    }
                });
    }

    /**
     * 收集安全前沿。
     *
     * <p>服务端会取 DB、隔离器和操作员三者前沿的最大值。请求中较小的值
     * 不会让边界回退；更大的值会导致尾部永久跳号。</p>
     */
    @PostMapping("/slot-failovers/{sessionId}/frontier")
    public AdminOperationResponse<SlotFailoverSession> collectFrontier(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CollectSlotFrontierRequest request) {
        final AdminPrincipal principal = requireWrite(token, null, null,
                AdminPermission.SLOT_FAILOVER_ORCHESTRATE);
        request.validate();
        final SlotFailoverSession target = requireSession(sessionId);
        return execute("SLOT_FAILOVER_COLLECT_FRONTIER",
                target.getSceneId(), target.getSlotId(), request, principal,
                new FailoverAction() {
                    @Override
                    public SlotFailoverSession run() {
                        return failoverService.collectFrontier(sessionId,
                                request.getOperatorSafeEnd());
                    }
                });
    }

    /**
     * 提升 epoch 并切换 DB_ONLY。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验 SLOT_FAILOVER_ORCHESTRATE 权限和确认文案；</li>
     *   <li>一次性消费 PROMOTE_DB_ONLY 审批单；</li>
     *   <li>会话进入 PROMOTING；</li>
     *   <li>调用 DB 权威 CAS 提升 epoch；</li>
     *   <li>成功后会话进入 PROMOTED。</li>
     * </ol>
     */
    @PostMapping("/slot-failovers/{sessionId}/promote")
    public AdminOperationResponse<SlotFailoverSession> promote(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody PromoteSlotFailoverRequest request) {
        final AdminPrincipal principal = requireWrite(token, null, null,
                AdminPermission.SLOT_FAILOVER_ORCHESTRATE);
        request.validate();
        final SlotFailoverSession target = requireSession(sessionId);
        return execute("PROMOTE_DB_ONLY", target.getSceneId(),
                target.getSlotId(), request, principal,
                new FailoverAction() {
                    @Override
                    public SlotFailoverSession run() {
                        // 审批必须在底层动作前消费；即使后续 DB 提升
                        // 失败，也不能复用同一审批单，必须重新申请。
                        approvalService.consume(request.getApprovalId(),
                                "PROMOTE_DB_ONLY", target.getSceneId(),
                                Integer.valueOf(target.getSlotId()), principal,
                                System.currentTimeMillis());
                        return failoverService.promote(sessionId);
                    }
                });
    }

    /**
     * 取消提升前会话。
     *
     * <p>取消不会自动 resume 槽。槽保持 FROZEN 是安全默认值。</p>
     */
    @PostMapping("/slot-failovers/{sessionId}/cancel")
    public AdminOperationResponse<SlotFailoverSession> cancel(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CancelSlotFailoverRequest request) {
        final AdminPrincipal principal = requireWrite(token, null, null,
                AdminPermission.SLOT_FAILOVER_ORCHESTRATE);
        request.validate();
        final SlotFailoverSession target = requireSession(sessionId);
        return execute("SLOT_FAILOVER_CANCEL", target.getSceneId(),
                target.getSlotId(), request, principal,
                new FailoverAction() {
                    @Override
                    public SlotFailoverSession run() {
                        return failoverService.cancel(sessionId,
                                request.getReason());
                    }
                });
    }

    /** 查询单个会话；不存在时返回 404 语义。 */
    @GetMapping("/slot-failovers/{sessionId}")
    public SlotFailoverSession get(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.SLOT_READ);
        return requireSession(sessionId);
    }

    /** 查询会话列表，支持 scene、slot 和 status 过滤。 */
    @GetMapping("/slot-failovers")
    public List<SlotFailoverSession> list(
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String sceneId,
            @RequestParam(required = false) Integer slotId,
            @RequestParam(required = false) SlotFailoverStatus status,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.SLOT_READ);
        if (limit <= 0 || limit > 1000) {
            throw new IllegalArgumentException(
                    "limit must be between 1 and 1000");
        }
        if (slotId != null && (slotId < 0 || slotId > 255)) {
            throw new IllegalArgumentException(
                    "slotId must be between 0 and 255");
        }
        return failoverService.list(new SlotFailoverQuery(limit, sceneId,
                slotId, status));
    }

    private AdminPrincipal authenticate(String token,
                                        AdminPermission permission) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal, permission);
        return principal;
    }

    private AdminPrincipal requireWrite(String token, String sceneId,
                                        Integer slotId,
                                        AdminPermission permission) {
        return authenticate(token, permission);
    }

    private SlotFailoverSession requireSession(String sessionId) {
        SlotFailoverSession session = failoverService.get(sessionId);
        if (session == null) {
            throw new AegisIdException(
                    "slot failover session not found: " + sessionId);
        }
        return session;
    }

    /**
     * 统一包装会话推进动作的审计。
     *
     * <p>每次请求都会留下 SUBMITTED 与 SUCCESS/FAILED 两条审计；如果进程
     * 在动作后崩溃，至少能看到 SUBMITTED，用于事后人工恢复。</p>
     */
    private AdminOperationResponse<SlotFailoverSession> execute(
            String operationType, String sceneId, int slotId,
            AdminOperationRequest request, AdminPrincipal principal,
            FailoverAction action) {
        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(
                operationId, operationType, sceneId, Integer.valueOf(slotId),
                principal.getUserId(), principal.getSourceType(),
                request.getReason(), AdminAuditStatus.SUBMITTED,
                System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            SlotFailoverSession result = action.run();
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.SUCCESS, System.currentTimeMillis(),
                    "slot failover " + result.getSessionId() + " "
                            + result.getStatus()));
            return new AdminOperationResponse<SlotFailoverSession>(
                    operationId, "SUCCESS", result);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.FAILED, System.currentTimeMillis(),
                    ex.getMessage()));
            throw ex;
        }
    }

    /** 内部动作回调，隔离审计包装和会话状态推进。 */
    private interface FailoverAction {
        SlotFailoverSession run();
    }
}
