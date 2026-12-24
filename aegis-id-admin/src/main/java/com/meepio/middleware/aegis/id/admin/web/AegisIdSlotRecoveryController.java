package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.api.AdminOperationRequest;
import com.meepio.middleware.aegis.id.admin.api.AdminOperationResponse;
import com.meepio.middleware.aegis.id.admin.api.CancelSlotRecoveryRequest;
import com.meepio.middleware.aegis.id.admin.api.IsolateOldEntryRequest;
import com.meepio.middleware.aegis.id.admin.api.RecoverSlotRequest;
import com.meepio.middleware.aegis.id.admin.api.StartSlotRecoveryRequest;
import com.meepio.middleware.aegis.id.admin.api.VerifyRedisRecoveryRequest;
import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalService;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryQuery;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryService;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoverySession;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStatus;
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
 * DB_ONLY 槽恢复编排 API。
 *
 * <p>控制器把一次恢复拆成四个必须顺序执行的证据动作：创建会话、验证新
 * Redis bucket、隔离旧入口、审批后恢复。请求体中的 approved、bucket 名称
 * 或隔离证据都不能直接证明物理状态；真正结论分别来自就绪适配器、隔离
 * 适配器和 DB 权威 CAS。</p>
 */
@RestController
@RequestMapping("/api")
public final class AegisIdSlotRecoveryController {

    /** 与其他管理 API 一致的认证请求头。 */
    public static final String TOKEN_HEADER = "X-Aegis-Admin-Token";

    /** DB_ONLY 恢复编排服务。 */
    private final SlotRecoveryService recoveryService;

    /** 管理安全器，负责认证和权限检查。 */
    private final AdminSecurityManager securityManager;

    /** 审批服务，用于一次性消费 RECOVER_DB_ONLY 审批单。 */
    private final AdminApprovalService approvalService;

    /** 管理操作审计。 */
    private final AdminAuditRecorder auditRecorder;

    public AegisIdSlotRecoveryController(
            SlotRecoveryService recoveryService,
            AdminSecurityManager securityManager,
            AdminApprovalService approvalService,
            AdminAuditRecorder auditRecorder) {
        if (recoveryService == null) {
            throw new IllegalArgumentException(
                    "recoveryService must not be null");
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
        this.recoveryService = recoveryService;
        this.securityManager = securityManager;
        this.approvalService = approvalService;
        this.auditRecorder = auditRecorder;
    }

    /**
     * 创建 DB_ONLY 恢复会话。
     *
     * <p>执行流程：认证 -> 校验编排权限 -> 校验请求 -> 校验槽身份 ->
     * 创建 CREATED 会话 -> 记录审计。</p>
     */
    @PostMapping("/slots/{sceneId}/{slotId}/recovery-sessions")
    public AdminOperationResponse<SlotRecoverySession> start(
            @PathVariable String sceneId,
            @PathVariable int slotId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody StartSlotRecoveryRequest request) {
        final AdminPrincipal principal = requireWrite(token,
                AdminPermission.SLOT_RECOVERY_ORCHESTRATE);
        request.validate();
        return execute("SLOT_RECOVERY_START", sceneId, slotId, request,
                principal, new RecoveryAction() {
                    @Override
                    public SlotRecoverySession run() {
                        return recoveryService.start(sceneId, slotId,
                                request.getExpectedEpoch(),
                                request.getExpectedRouteVersion(),
                                request.getNewRedisBucket(), principal,
                                request.getReason());
                    }
                });
    }

    /**
     * 独立验证新 Redis bucket。
     *
     * <p>请求只携带人工辅助证据；verified 结论必须由
     * RedisRecoveryReadinessManager 重新探测，并且 bucket 必须与会话声明
     * 完全一致。</p>
     */
    @PostMapping("/slot-recoveries/{sessionId}/verify-redis")
    public AdminOperationResponse<SlotRecoverySession> verifyRedis(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody VerifyRedisRecoveryRequest request) {
        final AdminPrincipal principal = requireWrite(token,
                AdminPermission.SLOT_RECOVERY_ORCHESTRATE);
        request.validate();
        final SlotRecoverySession target = requireSession(sessionId);
        return execute("SLOT_RECOVERY_VERIFY_REDIS", target.getSceneId(),
                target.getSlotId(), request, principal,
                new RecoveryAction() {
                    @Override
                    public SlotRecoverySession run() {
                        return recoveryService.verifyRedis(sessionId,
                                request.getOperatorEvidence());
                    }
                });
    }

    /**
     * 执行并验证旧 DB_ONLY 入口隔离。
     *
     * <p>适配器必须 isolate + verify 两次确认。任一失败都会话停留在
     * REDIS_READY，不允许进入恢复执行阶段。</p>
     */
    @PostMapping("/slot-recoveries/{sessionId}/isolate-old-entry")
    public AdminOperationResponse<SlotRecoverySession> isolateOldEntry(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody IsolateOldEntryRequest request) {
        final AdminPrincipal principal = requireWrite(token,
                AdminPermission.SLOT_RECOVERY_ORCHESTRATE);
        request.validate();
        final SlotRecoverySession target = requireSession(sessionId);
        return execute("SLOT_RECOVERY_ISOLATE_OLD_ENTRY",
                target.getSceneId(), target.getSlotId(), request, principal,
                new RecoveryAction() {
                    @Override
                    public SlotRecoverySession run() {
                        return recoveryService.isolateOldEntry(sessionId,
                                request.getEvidence());
                    }
                });
    }

    /**
     * 消费审批并执行权威恢复。
     *
     * <p>执行流程：认证 -> 权限校验 -> 会话必须是 OLD_ENTRY_ISOLATED ->
     * 一次性消费 RECOVER_DB_ONLY 审批 -> 服务推进 RECOVERING -> 调用
     * resumeSlotFromDbOnly -> 写 RECOVERED。</p>
     */
    @PostMapping("/slot-recoveries/{sessionId}/recover")
    public AdminOperationResponse<SlotRecoverySession> recover(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody RecoverSlotRequest request) {
        final AdminPrincipal principal = requireWrite(token,
                AdminPermission.SLOT_RECOVERY_ORCHESTRATE);
        request.validate();
        final SlotRecoverySession target = requireSession(sessionId);
        return execute("SLOT_RECOVERY_RECOVER", target.getSceneId(),
                target.getSlotId(), request, principal,
                new RecoveryAction() {
                    @Override
                    public SlotRecoverySession run() {
                        SlotRecoverySession current = requireSession(sessionId);
                        if (current.getStatus()
                                != SlotRecoveryStatus.OLD_ENTRY_ISOLATED) {
                            throw new IllegalStateException(
                                    "slot recovery session must be "
                                            + SlotRecoveryStatus.OLD_ENTRY_ISOLATED
                                            + ", actual="
                                            + current.getStatus());
                        }
                        approvalService.consume(request.getApprovalId(),
                                "RECOVER_DB_ONLY", current.getSceneId(),
                                Integer.valueOf(current.getSlotId()), principal,
                                System.currentTimeMillis());
                        return recoveryService.recover(sessionId);
                    }
                });
    }

    /**
     * 取消恢复前会话。
     *
     * <p>取消不会改变槽状态，DB_ONLY 保持不变；RECOVERING 不能取消，
     * 因为审批已消费且权威恢复结果可能已提交。</p>
     */
    @PostMapping("/slot-recoveries/{sessionId}/cancel")
    public AdminOperationResponse<SlotRecoverySession> cancel(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody CancelSlotRecoveryRequest request) {
        final AdminPrincipal principal = requireWrite(token,
                AdminPermission.SLOT_RECOVERY_ORCHESTRATE);
        request.validate();
        final SlotRecoverySession target = requireSession(sessionId);
        return execute("SLOT_RECOVERY_CANCEL", target.getSceneId(),
                target.getSlotId(), request, principal,
                new RecoveryAction() {
                    @Override
                    public SlotRecoverySession run() {
                        return recoveryService.cancel(sessionId,
                                request.getReason());
                    }
                });
    }

    /** 查询单个恢复会话；不存在时返回 404 语义。 */
    @GetMapping("/slot-recoveries/{sessionId}")
    public SlotRecoverySession get(
            @PathVariable String sessionId,
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        authenticate(token, AdminPermission.SLOT_READ);
        return requireSession(sessionId);
    }

    /** 查询恢复会话列表，支持 scene、slot 和 status 过滤。 */
    @GetMapping("/slot-recoveries")
    public List<SlotRecoverySession> list(
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String sceneId,
            @RequestParam(required = false) Integer slotId,
            @RequestParam(required = false) SlotRecoveryStatus status,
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
        return recoveryService.list(new SlotRecoveryQuery(limit, sceneId,
                slotId, status));
    }

    /** 认证并检查权限。 */
    private AdminPrincipal authenticate(String token,
                                        AdminPermission permission) {
        AdminPrincipal principal = securityManager.authenticate(token);
        securityManager.requirePermission(principal, permission);
        return principal;
    }

    /** 写操作统一走权限检查。资源级隔离由宿主安全器或后续归属模型补充。 */
    private AdminPrincipal requireWrite(String token,
                                        AdminPermission permission) {
        return authenticate(token, permission);
    }

    private SlotRecoverySession requireSession(String sessionId) {
        SlotRecoverySession session = recoveryService.get(sessionId);
        if (session == null) {
            throw new AegisIdException(
                    "slot recovery session not found: " + sessionId);
        }
        return session;
    }

    /**
     * 统一包装恢复动作审计。
     *
     * <p>每次请求记录 SUBMITTED 与 SUCCESS/FAILED；如果进程在动作后崩溃，
     *至少能看到 SUBMITTED，用于事后还原操作链。</p>
     */
    private AdminOperationResponse<SlotRecoverySession> execute(
            String operationType, String sceneId, int slotId,
            AdminOperationRequest request, AdminPrincipal principal,
            RecoveryAction action) {
        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(
                operationId, operationType, sceneId, Integer.valueOf(slotId),
                principal.getUserId(), principal.getSourceType(),
                request.getReason(), AdminAuditStatus.SUBMITTED,
                System.currentTimeMillis(), null);
        auditRecorder.record(submitted);
        try {
            SlotRecoverySession result = action.run();
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.SUCCESS, System.currentTimeMillis(),
                    "slot recovery " + result.getSessionId() + " "
                            + result.getStatus()));
            return new AdminOperationResponse<SlotRecoverySession>(
                    operationId, "SUCCESS", result);
        } catch (RuntimeException ex) {
            auditRecorder.record(submitted.withStatus(
                    AdminAuditStatus.FAILED, System.currentTimeMillis(),
                    ex.getMessage()));
            throw ex;
        }
    }

    /** 内部动作回调，隔离审计包装和状态机推进。 */
    private interface RecoveryAction {
        SlotRecoverySession run();
    }
}
