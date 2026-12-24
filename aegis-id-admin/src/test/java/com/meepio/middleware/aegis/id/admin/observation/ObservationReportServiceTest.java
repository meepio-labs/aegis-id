package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.failover.InMemorySlotFailoverStore;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverSession;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverStatus;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverStore;
import com.meepio.middleware.aegis.id.admin.recovery.InMemorySlotRecoveryStore;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoverySession;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStatus;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStore;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.reconcile.InMemoryReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionRecord;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 生产观测报表聚合语义测试。
 *
 * <p>报表的价值在于把“确定事实”和“不确定风险”分开。测试重点覆盖五个
 * 容易误读的边界：</p>
 * <ol>
 *   <li>业务样本 / DB 重叠是已确认重复，Redis 回退只是风险；</li>
 *   <li>PROMOTED 会话的跳号是安全上界，且只统计提升终态；</li>
 *   <li>证据源缺失时必须显式暴露 unavailable，不能把空列表伪装成健康；</li>
 *   <li>停滞原因按槽聚合，运行态异常和对账异常同时出现时都保留；</li>
 *   <li>容量采用“预占即消耗”，阈值分级不能被人工计算规则改变。</li>
 * </ol>
 */
public class ObservationReportServiceTest {

    private static final String SCENE_ID = "order";
    private static final long NOW = 1_000_000L;

    private AegisIdService idService;
    private AdminConsoleProperties properties;

    @Before
    public void setUp() {
        idService = mock(AegisIdService.class);
        properties = new AdminConsoleProperties();
        properties.getObservation().setStallWarningAfterMillis(60_000L);
        properties.getObservation().setCapacityWarnPercent(70);
        properties.getObservation().setCapacityCriticalPercent(90);
    }

    @Test
    public void shouldSeparateConfirmedDuplicateFromRedisRollbackRisk() {
        Scene scene = scene();
        SlotState slot = slot(1000L, 1200L, SlotRuntimeState.NORMAL);
        when(idService.getScene(SCENE_ID)).thenReturn(scene);
        when(idService.listSlots(SCENE_ID)).thenReturn(Arrays.asList(slot));

        InMemoryReconciliationReportStore reportStore =
                new InMemoryReconciliationReportStore(100);
        reportStore.record(reconciliation("report-001",
                new ReconciliationIssue("BUSINESS_DUPLICATE_ID",
                        ReconciliationSeverity.CRITICAL,
                        "business duplicate", "100", "100"),
                new ReconciliationIssue("REDIS_EPOCH_ROLLBACK",
                        ReconciliationSeverity.CRITICAL,
                        "redis rollback", "18", "17")));

        ObservationReport report = service(reportStore, null, null)
                .report(new ObservationReportQuery(SCENE_ID, 100), NOW);

        assertEquals(2, report.getDuplicates().size());
        assertTrue(report.getDuplicates().get(0).isConfirmed());
        assertFalse(report.getDuplicates().get(1).isConfirmed());
        assertEquals(1, report.getSummary().getConfirmedDuplicateCount());
        assertEquals(1, report.getSummary().getDuplicateRiskCount());
        assertTrue(report.isReconciliationHistoryAvailable());
        assertFalse(report.isFailoverHistoryAvailable());
        assertFalse(report.isRecoveryHistoryAvailable());
    }

    @Test
    public void shouldEstimateOnlyPromotedSkipAndCalculateRecoveryLatency() {
        Scene scene = scene();
        SlotState slot = slot(1000L, 1200L, SlotRuntimeState.NORMAL);
        when(idService.getScene(SCENE_ID)).thenReturn(scene);
        when(idService.listSlots(SCENE_ID)).thenReturn(Arrays.asList(slot));

        SlotFailoverStore failoverStore = new InMemorySlotFailoverStore(100);
        SlotFailoverSession promoted = SlotFailoverSession
                .frozen("failover-001", SCENE_ID, 3, 18L, 1000L,
                        "operator-001", "redis rollback", NOW - 500L)
                .withIsolation("proxy-ticket", Long.valueOf(1100L), NOW - 400L)
                .withCollectedFrontier(Long.valueOf(1200L), 1200L, NOW - 300L)
                .withPromoting(NOW - 200L)
                .withPromoted(19L, 1200L, NOW - 100L);
        assertTrue(failoverStore.insert(promoted));

        SlotRecoveryStore recoveryStore = new InMemorySlotRecoveryStore(100);
        SlotRecoverySession recovered = SlotRecoverySession
                .created("recovery-001", SCENE_ID, 3, 19L, 8L, 1200L,
                        "redis-bucket-new", "operator-001", "redis repaired",
                        NOW - 1000L)
                .withRedisReady("redis-init-ticket", NOW - 700L)
                .withOldEntryIsolated("proxy-close-ticket", NOW - 400L)
                .withRecovering(NOW - 200L)
                .withRecovered(9L, NOW - 100L);
        assertTrue(recoveryStore.insert(recovered));

        ObservationReport report = service(null, failoverStore, recoveryStore)
                .report(new ObservationReportQuery(SCENE_ID, 100), NOW);

        assertEquals(1, report.getSkips().size());
        assertEquals(SlotFailoverStatus.PROMOTED.name()
                        + " session must be included",
                200L, report.getSkips().get(0).getEstimatedSkippedCount());
        assertEquals(200L,
                report.getSummary().getEstimatedSkippedIdCount());
        assertEquals(1, report.getRecoveries().size());
        assertEquals(SlotRecoveryStatus.RECOVERED.name()
                        + " session must count recovered latency",
                Long.valueOf(900L),
                report.getRecoveries().get(0).getLatencyMillis());
        assertEquals(900L,
                report.getSummary().getMaxRecoveryLatencyMillis());
        assertFalse(report.isReconciliationHistoryAvailable());
        assertTrue(report.isFailoverHistoryAvailable());
        assertTrue(report.isRecoveryHistoryAvailable());
    }

    @Test
    public void shouldAggregateStallReasonsAndApplyPreauthorizationCapacity() {
        Scene scene = scene();
        SlotState frozenSlot = slot(1000L, 1200L,
                SlotRuntimeState.FROZEN);
        long maxSequence = IdLayout.V1_SLOT8_SEQ55.maxSequence();
        SlotState criticalSlot = slot(
                maxSequence - 1L,
                maxSequence + 2L,
                SlotRuntimeState.NORMAL);
        when(idService.getScene(SCENE_ID)).thenReturn(scene);
        when(idService.listSlots(SCENE_ID)).thenReturn(
                Arrays.asList(frozenSlot, criticalSlot));

        ObservationReport report = service(null, null, null)
                .report(new ObservationReportQuery(SCENE_ID, 100), NOW);

        assertEquals(2, report.getStalls().size());
        assertEquals(2, report.getStalls().get(0).getReasons().size());
        assertEquals("RUNTIME_STATE_FROZEN",
                report.getStalls().get(0).getReasons().get(0));
        assertEquals("RECONCILIATION_HISTORY_UNAVAILABLE",
                report.getStalls().get(0).getReasons().get(1));
        assertEquals(2, report.getCapacities().size());
        assertEquals("NORMAL", report.getCapacities().get(0).getLevel());
        assertEquals("CRITICAL", report.getCapacities().get(1).getLevel());
        assertTrue(report.getCapacities().get(1).isOverCapacity());
        assertEquals(1, report.getSummary().getCapacityCriticalCount());
    }

    @Test
    public void shouldExposeMissingEvidenceSourcesInsteadOfReportingHealthy() {
        when(idService.getScene(SCENE_ID)).thenReturn(scene());
        when(idService.listSlots(SCENE_ID)).thenReturn(Arrays.asList(
                slot(1000L, 1200L, SlotRuntimeState.NORMAL)));

        ObservationReport report = service(null, null, null)
                .report(new ObservationReportQuery(SCENE_ID, 100), NOW);

        assertFalse(report.isReconciliationHistoryAvailable());
        assertFalse(report.isFailoverHistoryAvailable());
        assertFalse(report.isRecoveryHistoryAvailable());
        assertEquals(0, report.getDuplicates().size());
        assertEquals(0, report.getSkips().size());
        assertEquals(0, report.getRecoveries().size());
    }

    private ObservationReportService service(
            ReconciliationReportStore reportStore,
            SlotFailoverStore failoverStore,
            SlotRecoveryStore recoveryStore) {
        return new ObservationReportService(idService, reportStore,
                failoverStore, recoveryStore, properties);
    }

    private ReconciliationExecutionRecord reconciliation(String reportId,
            ReconciliationIssue... issues) {
        return ReconciliationExecutionRecord.success(reportId,
                new ReconciliationReport(SCENE_ID, 3, NOW - 1000L,
                        Arrays.asList(issues)),
                NOW - 1000L, NOW - 500L);
    }

    private Scene scene() {
        return new Scene(SCENE_ID, IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
    }

    private SlotState slot(long currentSeq, long authorizedEnd,
            SlotRuntimeState state) {
        return new SlotState(SCENE_ID, 3, 18L, 7L, state, currentSeq,
                authorizedEnd, "owner-a", 1L);
    }
}
