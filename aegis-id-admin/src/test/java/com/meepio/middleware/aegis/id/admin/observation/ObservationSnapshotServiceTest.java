package com.meepio.middleware.aegis.id.admin.observation;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 生产观测快照服务测试。
 *
 * <p>快照层是趋势分析的证据底座。这里重点验证三个契约：</p>
 * <ol>
 *   <li>报表 Summary 必须原样落快照，不能在落库前做二次推导；</li>
 *   <li>查询窗口为左闭右开，相邻窗口不能重复读取同一条快照；</li>
 *   <li>内存存储容量耗尽必须显式失败，不能淘汰历史制造平稳假象。</li>
 * </ol>
 */
public class ObservationSnapshotServiceTest {

    private static final String SCENE_ID = "order";

    private InMemoryObservationSnapshotStore store;
    private ObservationSnapshotService service;

    @Before
    public void setUp() {
        store = new InMemoryObservationSnapshotStore(2);
        service = new ObservationSnapshotService(store);
    }

    @Test
    public void shouldRecordSummaryAndDataAvailabilityWithoutRewriting() {
        assertTrue(service.record(report(1_000L, summary(1, 2, 30, 2, 900, 1, 1),
                true, true, true)));

        List<ObservationSnapshot> snapshots = service.list(
                new ObservationSnapshotQuery(SCENE_ID, 1_000L, 2_000L, 10));

        assertEquals(1, snapshots.size());
        ObservationSnapshot snapshot = snapshots.get(0);
        assertEquals(SCENE_ID, snapshot.getSceneId());
        assertEquals(1_000L, snapshot.getCapturedAtMillis());
        assertTrue(snapshot.isReconciliationHistoryAvailable());
        assertTrue(snapshot.isFailoverHistoryAvailable());
        assertTrue(snapshot.isRecoveryHistoryAvailable());
        assertEquals(1, snapshot.getConfirmedDuplicateCount());
        assertEquals(2, snapshot.getDuplicateRiskCount());
        assertEquals(30, snapshot.getSkipSessionCount());
        assertEquals(2, snapshot.getStalledSlotCount());
        assertEquals(900, snapshot.getMaxRecoveryLatencyMillis());
        assertEquals(1, snapshot.getCapacityWarningCount());
        assertEquals(1, snapshot.getCapacityCriticalCount());
    }

    /**
     * 左闭右开窗口是趋势查询的基本边界。
     *
     * <p>如果终点使用闭区间，边界快照会同时出现在两个小时窗口，峰值和
     * 快照数都会被重复计算，值班会误判风险持续时间。</p>
     */
    @Test
    public void shouldUseLeftClosedRightOpenTimeWindow() {
        service.record(report(1_000L, summary(1, 1, 1, 1, 1, 1, 1),
                true, true, true));

        List<ObservationSnapshot> firstWindow = service.list(
                new ObservationSnapshotQuery(SCENE_ID, 1_000L, 2_000L, 10));
        List<ObservationSnapshot> secondWindow = service.list(
                new ObservationSnapshotQuery(SCENE_ID, 2_000L, 3_000L, 10));

        assertEquals(1, firstWindow.size());
        assertEquals(0, secondWindow.size());
    }

    /** 证据源缺失必须随快照保存，趋势层据此输出 dataComplete=false。 */
    @Test
    public void shouldPersistIncompleteEvidenceFlag() {
        service.record(report(1_000L, summary(0, 0, 0, 0, 0, 0, 0),
                false, true, true));

        ObservationSnapshot snapshot = service.list(
                new ObservationSnapshotQuery(SCENE_ID, 1_000L, 2_000L, 10))
                .get(0);

        assertFalse(snapshot.isReconciliationHistoryAvailable());
        assertTrue(snapshot.isFailoverHistoryAvailable());
        assertTrue(snapshot.isRecoveryHistoryAvailable());
    }

    /**
     * 容量耗尽时必须拒绝写入。
     *
     * <p>趋势数据代表历史证据，淘汰任意一条都会让峰值消失。生产实现
     * 同样不允许通过覆盖旧快照来“腾容量”，只能通过保留策略显式归档。</p>
     */
    @Test
    public void shouldRejectInsertWhenInMemoryCapacityIsExhausted() {
        service.record(report(1_000L, summary(1, 1, 1, 1, 1, 1, 1),
                true, true, true));
        service.record(report(1_100L, summary(1, 1, 1, 1, 1, 1, 1),
                true, true, true));

        try {
            service.record(report(1_200L, summary(1, 1, 1, 1, 1, 1, 1),
                    true, true, true));
            fail("snapshot history must not be silently evicted");
        } catch (IllegalStateException expected) {
            assertEquals(2, store.list(new ObservationSnapshotQuery(null,
                    0L, 10_000L, 10)).size());
        }
    }

    private static ObservationReport report(long generatedAtMillis,
                                            ObservationReport.Summary summary,
                                            boolean reconciliationAvailable,
                                            boolean failoverAvailable,
                                            boolean recoveryAvailable) {
        return new ObservationReport(
                generatedAtMillis,
                SCENE_ID,
                100,
                1,
                1,
                reconciliationAvailable,
                failoverAvailable,
                recoveryAvailable,
                summary,
                Collections.<ObservationReport.DuplicateFinding>emptyList(),
                Collections.<ObservationReport.SkipFinding>emptyList(),
                Collections.<ObservationReport.StallFinding>emptyList(),
                Collections.<ObservationReport.RecoveryFinding>emptyList(),
                Collections.<ObservationReport.CapacityFinding>emptyList());
    }

    private static ObservationReport.Summary summary(int confirmed,
                                                     int risk,
                                                     int skipSessions,
                                                     int stalled,
                                                     long recoveryLatency,
                                                     int capacityWarning,
                                                     int capacityCritical) {
        return new ObservationReport.Summary(
                confirmed,
                risk,
                skipSessions,
                100L,
                stalled,
                1,
                1,
                recoveryLatency,
                capacityWarning,
                capacityCritical);
    }
}
