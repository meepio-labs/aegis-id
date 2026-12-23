package com.meepio.middleware.aegis.id.admin.incident;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * CRITICAL 自动事件监听器的证据链测试。
 *
 * <p>该监听器的优先级是“事件落库优先于审计”。测试必须覆盖：</p>
 * <ol>
 *   <li>正常创建事件并写 SUBMITTED / SUCCESS 审计；</li>
 *   <li>事件创建失败写 FAILED 审计并抛出；</li>
 *   <li>SUBMITTED 审计失败不阻断事件创建，但最终抛出；</li>
 *   <li>非 CRITICAL 和对账执行失败不制造 P0 事件风暴。</li>
 * </ol>
 */
public class CriticalReconciliationIncidentListenerTest {

    /**
     * 事件存储 mock。AdminIncidentService 是 final 类，不能被 Mockito mock；
     * 这里使用真实服务 + 可控存储接口，保持测试聚焦监听器行为。
     */
    private final AdminIncidentStore incidentStore = mock(AdminIncidentStore.class);

    /** 真实事件服务；其内部行为已有 AdminIncidentServiceTest 覆盖。 */
    private final AdminIncidentService incidentService =
            new AdminIncidentService(incidentStore);
    private final AdminAuditRecorder auditRecorder =
            mock(AdminAuditRecorder.class);
    private final CriticalReconciliationIncidentListener listener =
            new CriticalReconciliationIncidentListener(incidentService,
                    auditRecorder);

    @Before
    public void setUp() {
        // Mockito 对 final 类默认无法 mock；AdminIncidentRecord 当前未 final，
        // 此处用真实快照代表事件服务返回值，避免测试实现细节。
    }

    @Test
    public void shouldCreateIncidentAndWriteSubmittedAndSuccessAudit() {
        when(incidentStore.getBySourceFingerprint(any(String.class)))
                .thenReturn(null);
        when(incidentStore.insert(any(AdminIncidentRecord.class)))
                .thenReturn(true);

        listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.SUBMITTED, captor.getAllValues().get(0).getStatus());
        assertEquals(AdminAuditStatus.SUCCESS, captor.getAllValues().get(1).getStatus());
        assertEquals(CriticalReconciliationIncidentListener.OPERATION_TYPE,
                captor.getAllValues().get(0).getOperationType());
        assertEquals(CriticalReconciliationIncidentListener.OPERATOR,
                captor.getAllValues().get(0).getOperator());
        assertTrue(captor.getAllValues().get(0).getReason().contains(
                "REDIS_ALLOC_MISSING"));
        assertTrue(captor.getAllValues().get(1).getMessage().startsWith(
                "incident "));
        assertTrue(captor.getAllValues().get(1).getMessage().endsWith(" ready"));
    }

    @Test
    public void shouldIgnoreReportWithoutCriticalIssue() {
        listener.onReport(new ReconciliationReport("order", 3, 1000L,
                Collections.singletonList(new ReconciliationIssue("OBSERVED_PENDING",
                        ReconciliationSeverity.WARN, "warn", "100", "100"))));

        verifyNoInteractions(incidentStore, auditRecorder);
    }

    @Test
    public void shouldWriteFailedAuditAndRethrowWhenIncidentCreationFails() {
        RuntimeException failure = new IllegalStateException("incident DB unavailable");
        when(incidentStore.getBySourceFingerprint(any(String.class)))
                .thenThrow(failure);

        try {
            listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));
            fail("incident storage failure must be visible to reconciler");
        } catch (RuntimeException ex) {
            assertEquals(failure, ex);
        }

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.SUBMITTED,
                captor.getAllValues().get(0).getStatus());
        assertEquals(AdminAuditStatus.FAILED,
                captor.getAllValues().get(1).getStatus());
        assertEquals("incident DB unavailable",
                captor.getAllValues().get(1).getMessage());
    }

    @Test
    public void shouldPreferIncidentWhenSubmittedAuditFails() {
        when(incidentStore.getBySourceFingerprint(any(String.class)))
                .thenReturn(null);
        when(incidentStore.insert(any(AdminIncidentRecord.class)))
                .thenReturn(true);
        RuntimeException submittedFailure =
                new IllegalStateException("audit DB unavailable");
        doThrow(submittedFailure).doNothing().when(auditRecorder).record(
                any(AdminAuditRecord.class));

        try {
            listener.onReport(criticalReport("REDIS_ALLOC_MISSING"));
            fail("submitted audit failure must not be swallowed");
        } catch (RuntimeException ex) {
            assertEquals(submittedFailure, ex);
        }

        // 第一条 SUBMITTED 失败，第二条 SUCCESS 仍必须写入，形成事件成功证据。
        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.SUCCESS,
                captor.getAllValues().get(1).getStatus());
    }

    @Test
    public void shouldNotCreateIncidentWhenReconciliationExecutionFails() {
        listener.onError("order", 3, new IllegalStateException("redis timeout"));

        verifyNoInteractions(incidentStore, auditRecorder);
    }

    private static ReconciliationReport criticalReport(String code) {
        return new ReconciliationReport("order", 3, 1000L,
                Collections.singletonList(new ReconciliationIssue(code,
                        ReconciliationSeverity.CRITICAL, "critical", "expected",
                        "observed")));
    }

    private static AdminIncidentRecord incident(String eventId) {
        return new AdminIncidentRecord(
                eventId,
                AdminIncidentService.SOURCE_RECONCILIATION,
                "fingerprint-" + eventId,
                "order",
                3,
                AdminIncidentSeverity.P0,
                Collections.singletonList("REDIS_ALLOC_MISSING"),
                AdminIncidentStatus.OPEN,
                "CRITICAL reconciliation on order/3",
                "critical summary",
                AdminIncidentService.RECOMMEND_PROMOTE_DB_ONLY,
                "Redis execution state is suspect",
                null,
                null,
                AdminIncidentTicketStatus.NONE,
                null,
                1000L,
                1000L);
    }
}
