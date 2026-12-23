package com.meepio.middleware.aegis.id.admin.approval;

import com.meepio.middleware.aegis.id.admin.api.CreateApprovalRequest;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.web.AdminAuthorizationException;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * {@link AdminApprovalService} 的安全不变量测试。
 *
 * <p>这些测试刻意不依赖 HTTP 与数据库，专注验证审批协议本身：</p>
 * <ol>
 *   <li>发起人与审批人必须分离；</li>
 *   <li>PENDING -> APPROVED / REJECTED / CANCELED 是一次性状态迁移；</li>
 *   <li>APPROVED -> CONSUMED 只能成功一次；</li>
 *   <li>消费时操作类型、场景、槽和发起人必须完全匹配。</li>
 * </ol>
 */
public class AdminApprovalServiceTest {

    private AdminApprovalService service;

    @Before
    public void setUp() {
        service = new AdminApprovalService(
                new InMemoryAdminApprovalStore(100));
    }

    @Test
    public void shouldCompleteSubmitApproveAndConsumeLifecycle() {
        AdminApprovalRecord pending = submit("PROMOTE_DB_ONLY", "order", 3,
                "requester-001", "slot=3,target=epoch");

        assertEquals(AdminApprovalStatus.PENDING, pending.getStatus());
        assertEquals("requester-001", pending.getRequesterId());
        assertEquals("slot=3,target=epoch", pending.getTargetSnapshot());

        AdminApprovalRecord approved = service.approve(
                pending.getApprovalId(), principal("approver-001"),
                "incident confirmed", 200L);
        assertEquals(AdminApprovalStatus.APPROVED, approved.getStatus());
        assertEquals("approver-001", approved.getApproverId());
        assertEquals(200L, approved.getDecidedAtMillis());
        assertEquals(0L, approved.getConsumedAtMillis());

        service.consume(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                "order", 3, principal("requester-001"), 300L);
        AdminApprovalRecord consumed = service.get(pending.getApprovalId());
        assertEquals(AdminApprovalStatus.CONSUMED, consumed.getStatus());
        assertEquals(300L, consumed.getConsumedAtMillis());
    }

    @Test
    public void shouldRejectRequesterApprovingOwnRequest() {
        AdminApprovalRecord pending = submit("RESUME_SLOT", "order", 3,
                "requester-001", "slot=3");
        try {
            service.approve(pending.getApprovalId(),
                    principal("requester-001"), "self approve", 200L);
            fail("requester must not approve their own request");
        } catch (AdminAuthorizationException expected) {
            assertEquals(AdminApprovalStatus.PENDING,
                    service.get(pending.getApprovalId()).getStatus());
        }
    }

    @Test
    public void shouldMakeRejectedApprovalTerminal() {
        AdminApprovalRecord pending = submit("CLOSE_SCENE", "order", null,
                "requester-001", "scene=order");
        service.reject(pending.getApprovalId(), principal("approver-001"),
                "business owner rejected", 200L);

        try {
            service.approve(pending.getApprovalId(), principal("approver-002"),
                    "late approve", 300L);
            fail("rejected approval must not be approved");
        } catch (IllegalStateException expected) {
            assertEquals(AdminApprovalStatus.REJECTED,
                    service.get(pending.getApprovalId()).getStatus());
        }

        try {
            service.consume(pending.getApprovalId(), "CLOSE_SCENE", "order",
                    null, principal("requester-001"), 400L);
            fail("rejected approval must not be consumed");
        } catch (IllegalStateException expected) {
            assertEquals(AdminApprovalStatus.REJECTED,
                    service.get(pending.getApprovalId()).getStatus());
        }
    }

    @Test
    public void shouldAllowRequesterToCancelOnlyPendingApproval() {
        AdminApprovalRecord pending = submit("RESUME_SLOT", "order", 3,
                "requester-001", "slot=3");
        AdminApprovalRecord canceled = service.cancel(
                pending.getApprovalId(), principal("requester-001"),
                "duplicate request", 200L);

        assertEquals(AdminApprovalStatus.CANCELED, canceled.getStatus());
        assertEquals("requester-001", canceled.getApproverId());

        try {
            service.cancel(pending.getApprovalId(), principal("requester-001"),
                    "cancel again", 300L);
            fail("canceled approval cannot be canceled twice");
        } catch (IllegalStateException expected) {
            // 预期路径：终态不可重新打开。
        }
    }

    @Test
    public void shouldRejectCancellationFromAnotherPrincipal() {
        AdminApprovalRecord pending = submit("RESUME_SLOT", "order", 3,
                "requester-001", "slot=3");
        try {
            service.cancel(pending.getApprovalId(), principal("requester-002"),
                    "not my request", 200L);
            fail("only requester can cancel");
        } catch (AdminAuthorizationException expected) {
            assertEquals(AdminApprovalStatus.PENDING,
                    service.get(pending.getApprovalId()).getStatus());
        }
    }

    @Test
    public void shouldConsumeApprovalOnlyOnce() {
        AdminApprovalRecord pending = submit("PROMOTE_DB_ONLY", "order", 3,
                "requester-001", "slot=3");
        service.approve(pending.getApprovalId(), principal("approver-001"),
                "approved", 200L);

        service.consume(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                "order", 3, principal("requester-001"), 300L);
        try {
            service.consume(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                    "order", 3, principal("requester-001"), 301L);
            fail("approval must be consumed only once");
        } catch (IllegalStateException expected) {
            // 预期路径：第一次消费已经把状态改为 CONSUMED。
        }
    }

    @Test
    public void shouldRejectOperationThatDoesNotMatchApprovalTarget() {
        AdminApprovalRecord pending = submit("PROMOTE_DB_ONLY", "order", 3,
                "requester-001", "slot=3");
        service.approve(pending.getApprovalId(), principal("approver-001"),
                "approved", 200L);

        assertConsumeRejected(pending.getApprovalId(), "RESUME_SLOT",
                "order", 3, "requester-001");
        assertConsumeRejected(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                "payment", 3, "requester-001");
        assertConsumeRejected(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                "order", 4, "requester-001");

        try {
            service.consume(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                    "order", 3, principal("requester-002"), 300L);
            fail("only requester can consume approval");
        } catch (AdminAuthorizationException expected) {
            // 预期路径：审批消费资格属于发起人，其他主体不能替代执行。
        }

        // 所有不匹配尝试都不推进状态，审批单仍可被正确目标一次性消费。
        service.consume(pending.getApprovalId(), "PROMOTE_DB_ONLY",
                "order", 3, principal("requester-001"), 300L);
        assertEquals(AdminApprovalStatus.CONSUMED,
                service.get(pending.getApprovalId()).getStatus());
    }

    @Test
    public void shouldRequireTargetSnapshotForAuditEvidence() {
        CreateApprovalRequest request = request("RESUME_SLOT", "order", 3);
        try {
            service.submit(request, principal("requester-001"), " ", 100L);
            fail("target snapshot must not be blank");
        } catch (IllegalArgumentException expected) {
            // 预期路径：没有快照的审批单无法事后解释目标状态。
        }
    }

    @Test
    public void shouldRejectWhenInMemoryApprovalStoreIsFull() {
        AdminApprovalService limited = new AdminApprovalService(
                new InMemoryAdminApprovalStore(1));
        limited.submit(request("RESUME_SLOT", "order", 3),
                principal("requester-001"), "slot=3", 100L);

        try {
            limited.submit(request("CLOSE_SCENE", "payment", null),
                    principal("requester-002"), "scene=payment", 101L);
            fail("in-memory approval store must not evict approval evidence");
        } catch (IllegalStateException expected) {
            // 预期路径：容量满时显式失败，宿主必须改用持久化审批存储。
            assertEquals("in-memory approval store is full: 1",
                    expected.getMessage());
        }
    }

    @Test
    public void shouldListAndFilterApprovals() {
        submit("RESUME_SLOT", "order", 3, "requester-001", "slot=3");
        submit("CLOSE_SCENE", "payment", null, "requester-002", "scene=payment");

        List<AdminApprovalRecord> all = service.list(new AdminApprovalQuery(
                10, null, null, null, null, null));
        assertEquals(2, all.size());

        List<AdminApprovalRecord> pendingOrder = service.list(
                new AdminApprovalQuery(10, "order", null, null,
                        AdminApprovalStatus.PENDING, "requester-001"));
        assertEquals(1, pendingOrder.size());
        assertEquals("RESUME_SLOT", pendingOrder.get(0).getOperationType());
        assertEquals(3, pendingOrder.get(0).getSlotId().intValue());
    }

    private AdminApprovalRecord submit(String operationType,
                                       String sceneId,
                                       Integer slotId,
                                       String requesterId,
                                       String targetSnapshot) {
        return service.submit(request(operationType, sceneId, slotId),
                principal(requesterId), targetSnapshot, 100L);
    }

    private static CreateApprovalRequest request(String operationType,
                                                 String sceneId,
                                                 Integer slotId) {
        CreateApprovalRequest request = new CreateApprovalRequest();
        request.setOperationType(operationType);
        request.setSceneId(sceneId);
        request.setSlotId(slotId);
        request.setReason("approval test");
        request.setTargetSnapshot("target for " + operationType);
        return request;
    }

    private void assertConsumeRejected(String approvalId,
                                       String operationType,
                                       String sceneId,
                                       Integer slotId,
                                       String requesterId) {
        try {
            service.consume(approvalId, operationType, sceneId, slotId,
                    principal(requesterId), 300L);
            fail("approval target mismatch must be rejected");
        } catch (IllegalArgumentException expected) {
            // 预期路径：任一身份或目标字段不匹配都不允许消费。
        }
    }

    private static AdminPrincipal principal(String userId) {
        return new AdminPrincipal(userId, userId,
                Collections.singleton(AdminRole.ADMIN), "TEST",
                Collections.<String, String>emptyMap());
    }
}
