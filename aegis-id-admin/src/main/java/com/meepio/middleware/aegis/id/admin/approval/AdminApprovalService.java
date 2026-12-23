package com.meepio.middleware.aegis.id.admin.approval;

import com.meepio.middleware.aegis.id.admin.api.CreateApprovalRequest;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthorizationException;

import java.util.List;
import java.util.UUID;

/**
 * 内置管理审批服务。
 *
 * <p>该服务解决的是平台内高危操作的“双人复核”和一次性消费证据链，
 * 不是公司审批系统的完整替代。外部审批平台可以在宿主层实现同等接口，
 * 或先落成本服务，再通过审计导出与公司审批单关联。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * submit:
 *   1. 校验操作类型和目标字段
 *   2. 用服务端主体作为 requester
 *   3. 生成 approvalId
 *   4. 写 PENDING 记录
 *
 * approve / reject:
 *   1. 读取审批单
 *   2. 校验仍是 PENDING
 *   3. 校验 approver != requester
 *   4. CAS 写入 APPROVED / REJECTED
 *
 * consume:
 *   1. 读取审批单
 *   2. 校验 operationType / sceneId / slotId / requester 完全匹配
 *   3. CAS APPROVED -> CONSUMED
 *   4. 只有消费成功的请求才允许继续执行高危动作
 * </pre>
 */
public final class AdminApprovalService {

    /** 审批存储；生产应为 MyBatis 或公司审批平台适配实现。 */
    private final AdminApprovalStore store;

    public AdminApprovalService(AdminApprovalStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store must not be null");
        }
        this.store = store;
    }

    /** 提交审批申请，返回 PENDING 记录。 */
    public AdminApprovalRecord submit(CreateApprovalRequest request,
                                      AdminPrincipal requester,
                                      String targetSnapshot,
                                      long nowMillis) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        request.validate();
        if (requester == null || isBlank(requester.getUserId())) {
            throw new IllegalArgumentException("requester must not be blank");
        }
        if (isBlank(targetSnapshot)) {
            // 审批快照是事后解释“当时要改什么”的证据；没有快照的审批单
            // 无法与目标状态对账，也不允许持久化到非空列。
            throw new IllegalArgumentException(
                    "targetSnapshot must not be blank");
        }
        String approvalId = UUID.randomUUID().toString();
        AdminApprovalRecord record = AdminApprovalRecord.pending(
                approvalId,
                request.getOperationType(),
                request.getSceneId(),
                request.getSlotId(),
                requester.getUserId(),
                requester.getSourceType(),
                request.getReason(),
                normalizeSnapshot(targetSnapshot),
                nowMillis);
        if (!store.insert(record)) {
            throw new IllegalStateException(
                    "approval already exists: " + approvalId);
        }
        return record;
    }

    /** 审批通过。审批人不能是发起人。 */
    public AdminApprovalRecord approve(String approvalId,
                                       AdminPrincipal approver,
                                       String decisionReason,
                                       long nowMillis) {
        return decide(approvalId, approver, decisionReason,
                AdminApprovalStatus.APPROVED, nowMillis);
    }

    /** 审批拒绝。审批人不能是发起人。 */
    public AdminApprovalRecord reject(String approvalId,
                                      AdminPrincipal approver,
                                      String decisionReason,
                                      long nowMillis) {
        return decide(approvalId, approver, decisionReason,
                AdminApprovalStatus.REJECTED, nowMillis);
    }

    /** 发起人撤销 PENDING 审批单。 */
    public AdminApprovalRecord cancel(String approvalId,
                                      AdminPrincipal principal,
                                      String cancelReason,
                                      long nowMillis) {
        AdminApprovalRecord current = requireRecord(approvalId);
        requireRequester(current, principal);
        if (current.getStatus() != AdminApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "approval is not pending: " + current.getStatus());
        }
        AdminApprovalRecord target = current.withDecision(
                AdminApprovalStatus.CANCELED,
                principal.getUserId(), principal.getSourceType(),
                normalizeReason(cancelReason), nowMillis);
        if (!store.decide(approvalId, AdminApprovalStatus.PENDING, target)) {
            throw new IllegalStateException("approval state changed concurrently");
        }
        return store.get(approvalId);
    }

    /** 查询单个审批单。 */
    public AdminApprovalRecord get(String approvalId) {
        return requireRecord(approvalId);
    }

    /** 按条件查询审批列表。 */
    public List<AdminApprovalRecord> list(AdminApprovalQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException("approval query limit must be positive");
        }
        return store.list(query);
    }

    /**
     * 高危操作执行前一次性消费审批单。
     *
     * <p>该校验比 approved=true 更强：它绑定操作类型、目标、发起人和当前
     * 状态，并用 CAS 防止并发复用。消费发生在底层动作之前；如果底层动作
     * 失败，审批单仍保持 CONSUMED，后续必须重新申请，这符合安全优先原则。</p>
     */
    public void consume(String approvalId,
                        String operationType,
                        String sceneId,
                        Integer slotId,
                        AdminPrincipal principal,
                        long nowMillis) {
        if (isBlank(approvalId)) {
            throw new IllegalArgumentException("approvalId must not be blank");
        }
        AdminApprovalRecord record = requireRecord(approvalId);
        requireRequester(record, principal);
        requireMatch("operationType", operationType, record.getOperationType());
        requireMatch("sceneId", sceneId, record.getSceneId());
        requireSlotMatch(slotId, record.getSlotId());
        if (record.getStatus() != AdminApprovalStatus.APPROVED) {
            throw new IllegalStateException(
                    "approval is not approved: " + record.getStatus());
        }
        if (!store.consume(approvalId, AdminApprovalStatus.APPROVED, nowMillis)) {
            throw new IllegalStateException(
                    "approval was consumed or changed concurrently");
        }
    }

    private AdminApprovalRecord decide(String approvalId,
                                       AdminPrincipal approver,
                                       String decisionReason,
                                       AdminApprovalStatus targetStatus,
                                       long nowMillis) {
        if (approver == null || isBlank(approver.getUserId())) {
            throw new IllegalArgumentException("approver must not be blank");
        }
        AdminApprovalRecord current = requireRecord(approvalId);
        if (current.getRequesterId().equals(approver.getUserId())) {
            throw new AdminAuthorizationException(
                    "approval requester cannot approve their own request");
        }
        if (current.getStatus() != AdminApprovalStatus.PENDING) {
            throw new IllegalStateException(
                    "approval is not pending: " + current.getStatus());
        }
        AdminApprovalRecord target = current.withDecision(
                targetStatus,
                approver.getUserId(), approver.getSourceType(),
                normalizeReason(decisionReason), nowMillis);
        if (!store.decide(approvalId, AdminApprovalStatus.PENDING, target)) {
            throw new IllegalStateException("approval state changed concurrently");
        }
        return store.get(approvalId);
    }

    private AdminApprovalRecord requireRecord(String approvalId) {
        AdminApprovalRecord record = store.get(approvalId);
        if (record == null) {
            throw new IllegalArgumentException(
                    "approval not found: " + approvalId);
        }
        return record;
    }

    private static void requireRequester(AdminApprovalRecord record,
                                         AdminPrincipal principal) {
        if (principal == null
                || !record.getRequesterId().equals(principal.getUserId())) {
            throw new AdminAuthorizationException(
                    "only the approval requester can use this approval");
        }
    }

    private static void requireMatch(String field, String expected, String actual) {
        if (!safeEquals(expected, actual)) {
            throw new IllegalArgumentException(
                    "approval " + field + " does not match the operation");
        }
    }

    private static void requireSlotMatch(Integer expected, Integer actual) {
        if (!java.util.Objects.equals(expected, actual)) {
            throw new IllegalArgumentException(
                    "approval slotId does not match the operation");
        }
    }

    private static boolean safeEquals(String expected, String actual) {
        return expected == null ? actual == null : expected.equals(actual);
    }

    private static String normalizeSnapshot(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private static String normalizeReason(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
