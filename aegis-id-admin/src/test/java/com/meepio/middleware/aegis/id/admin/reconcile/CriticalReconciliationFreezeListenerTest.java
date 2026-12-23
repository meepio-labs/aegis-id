package com.meepio.middleware.aegis.id.admin.reconcile;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * CRITICAL 自动冻结监听器的行为测试。
 *
 * <p>测试覆盖产品语义的关键分支：</p>
 * <ol>
 *   <li>CRITICAL 且槽未冻结时，执行 freezeSlot 并写 SUBMITTED/SUCCESS 审计；</li>
 *   <li>非 CRITICAL 不触发自动动作；</li>
 *   <li>已 FROZEN 不重复冻结，避免 version 无限增长；</li>
 *   <li>冻结失败写 FAILED 审计并向上抛出；</li>
 *   <li>SUBMITTED 审计失败不阻断冻结，但异常仍向外暴露；</li>
 *   <li>对账执行失败不自动冻结。</li>
 * </ol>
 */
public class CriticalReconciliationFreezeListenerTest {

    private final AegisIdService service = mock(AegisIdService.class);
    private final AdminAuditRecorder auditRecorder = mock(AdminAuditRecorder.class);
    private final CriticalReconciliationFreezeListener listener =
            new CriticalReconciliationFreezeListener(service, auditRecorder);

    @Test
    public void shouldFreezeSlotAndWriteAuditWhenCriticalIssueFound() {
        when(service.getSlotState("order", 3)).thenReturn(slot(SlotRuntimeState.NORMAL));

        listener.onReport(criticalReport("REDIS_EPOCH_ROLLBACK",
                "REDIS_ALLOC_MISSING"));

        verify(service).freezeSlot("order", 3);
        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(captor.capture());

        List<AdminAuditRecord> records = captor.getAllValues();
        assertEquals(AdminAuditStatus.SUBMITTED, records.get(0).getStatus());
        assertEquals(AdminAuditStatus.SUCCESS, records.get(1).getStatus());
        assertEquals("AUTO_FREEZE_SLOT", records.get(0).getOperationType());
        assertEquals("aegis-id-reconciler", records.get(0).getOperator());
        assertEquals("SYSTEM_AUTO", records.get(0).getPrincipalSource());
        assertTrue(records.get(0).getReason().contains("REDIS_EPOCH_ROLLBACK"));
        assertTrue(records.get(0).getReason().contains("REDIS_ALLOC_MISSING"));
    }

    @Test
    public void shouldIgnoreReportWithoutCriticalIssue() {
        listener.onReport(new ReconciliationReport("order", 3,
                System.currentTimeMillis(), Collections.singletonList(
                        new ReconciliationIssue("OBSERVED_PENDING", ReconciliationSeverity.WARN,
                                "warn", "expected", "observed"))));

        verifyNoInteractions(service, auditRecorder);
    }

    @Test
    public void shouldSkipFreezeWhenSlotIsAlreadyFrozen() {
        when(service.getSlotState("order", 3)).thenReturn(slot(SlotRuntimeState.FROZEN));

        listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));

        verify(service, never()).freezeSlot("order", 3);
        verify(auditRecorder, never()).record(any(AdminAuditRecord.class));
    }

    @Test
    public void shouldWriteFailedAuditAndRethrowWhenFreezeFails() {
        when(service.getSlotState("order", 3)).thenReturn(slot(SlotRuntimeState.NORMAL));
        IllegalStateException failure =
                new IllegalStateException("db unavailable during freeze");
        doThrow(failure).when(service).freezeSlot("order", 3);

        try {
            listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));
            fail("freeze failure must be rethrown");
        } catch (RuntimeException ex) {
            assertEquals(failure, ex);
        }

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(captor.capture());
        List<AdminAuditRecord> records = captor.getAllValues();
        assertEquals(AdminAuditStatus.SUBMITTED, records.get(0).getStatus());
        assertEquals(AdminAuditStatus.FAILED, records.get(1).getStatus());
        assertEquals("db unavailable during freeze", records.get(1).getMessage());
    }

    @Test
    public void shouldStillFreezeWhenSubmittedAuditFailsAndRethrowAuditFailure() {
        when(service.getSlotState("order", 3)).thenReturn(slot(SlotRuntimeState.NORMAL));
        IllegalStateException auditFailure =
                new IllegalStateException("audit storage unavailable");
        // 第一次 record(SUBMITTED) 失败，第二次 record(SUCCESS) 成功。
        // 这验证冻结不能被审计故障阻断，同时控制面仍尝试补写终态证据。
        doThrow(auditFailure).doNothing().when(auditRecorder)
                .record(any(AdminAuditRecord.class));

        try {
            listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));
            fail("submitted audit failure must be rethrown after freeze");
        } catch (RuntimeException ex) {
            assertEquals(auditFailure, ex);
        }

        verify(service).freezeSlot("order", 3);
        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(captor.capture());
        List<AdminAuditRecord> records = captor.getAllValues();
        assertEquals(AdminAuditStatus.SUBMITTED, records.get(0).getStatus());
        assertEquals(AdminAuditStatus.SUCCESS, records.get(1).getStatus());
    }

    @Test
    public void shouldKeepSubmittedAuditFailureAsSuppressedWhenFreezeFails() {
        when(service.getSlotState("order", 3)).thenReturn(slot(SlotRuntimeState.NORMAL));
        IllegalStateException auditFailure =
                new IllegalStateException("audit storage unavailable");
        IllegalStateException freezeFailure =
                new IllegalStateException("db unavailable during freeze");
        doThrow(auditFailure).doThrow(auditFailure).when(auditRecorder)
                .record(any(AdminAuditRecord.class));
        doThrow(freezeFailure).when(service).freezeSlot("order", 3);

        try {
            listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));
            fail("freeze failure must be rethrown");
        } catch (RuntimeException ex) {
            assertEquals(freezeFailure, ex);
            assertEquals(1, ex.getSuppressed().length);
            assertEquals(auditFailure, ex.getSuppressed()[0]);
        }

        verify(service).freezeSlot("order", 3);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(any(AdminAuditRecord.class));
    }

    @Test
    public void shouldWriteFailedAuditWhenAuthorityStateCannotBeRead() {
        IllegalStateException failure =
                new IllegalStateException("authority unavailable");
        when(service.getSlotState("order", 3)).thenThrow(failure);

        try {
            listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));
            fail("state read failure must be rethrown");
        } catch (RuntimeException ex) {
            assertEquals(failure, ex);
        }

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder).record(captor.capture());
        AdminAuditRecord record = captor.getValue();
        assertEquals(AdminAuditStatus.FAILED, record.getStatus());
        assertEquals("authority unavailable", record.getMessage());
    }

    @Test
    public void shouldNotFreezeWhenReconciliationExecutionFails() {
        listener.onError("order", 3,
                new IllegalStateException("redis read timeout"));

        verifyNoInteractions(service, auditRecorder);
    }

    @Test
    public void shouldTruncateReasonToDatabaseColumnLimit() {
        List<ReconciliationIssue> issues = new ArrayList<ReconciliationIssue>();
        for (int i = 0; i < 100; i++) {
            issues.add(new ReconciliationIssue(
                    "LONG_CRITICAL_CODE_" + i, ReconciliationSeverity.CRITICAL,
                    "critical", "expected", "observed"));
        }
        ReconciliationReport report = new ReconciliationReport("order", 3,
                System.currentTimeMillis(), issues);
        when(service.getSlotState("order", 3)).thenReturn(slot(SlotRuntimeState.NORMAL));

        listener.onReport(report);

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, org.mockito.Mockito.times(2)).record(captor.capture());
        assertTrue(captor.getAllValues().get(0).getReason().length() <= 512);
    }

    private ReconciliationReport criticalReport(String... codes) {
        List<ReconciliationIssue> issues = new ArrayList<ReconciliationIssue>();
        for (String code : codes) {
            issues.add(new ReconciliationIssue(code, ReconciliationSeverity.CRITICAL,
                    "critical issue", "expected", "observed"));
        }
        return new ReconciliationReport("order", 3,
                System.currentTimeMillis(), issues);
    }

    private SlotState slot(SlotRuntimeState runtimeState) {
        return new SlotState("order", 3, 18L, 2L, runtimeState,
                1000L, 2000L, "owner", 1L);
    }
}
