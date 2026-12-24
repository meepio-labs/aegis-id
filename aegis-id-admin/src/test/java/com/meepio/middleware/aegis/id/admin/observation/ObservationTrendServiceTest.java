package com.meepio.middleware.aegis.id.admin.observation;

import org.junit.Before;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 生产观测趋势服务测试。
 *
 * <p>趋势接口的目标不是预测，而是回答两个问题：某个时间桶内风险峰值
 * 是多少、桶结束时处于什么水平。测试重点覆盖分桶边界、峰值保留和
 * dataComplete 的降级语义。</p>
 */
public class ObservationTrendServiceTest {

    private static final String SCENE_ID = "order";

    private InMemoryObservationSnapshotStore store;
    private ObservationTrendService service;

    @Before
    public void setUp() {
        store = new InMemoryObservationSnapshotStore(100);
        service = new ObservationTrendService(store);
    }

    @Test
    public void shouldAggregateSnapshotsIntoTimeBuckets() {
        insert(1_900L, summary(1, 1, 10, 1, 100, 1, 0), true);
        insert(1_999L, summary(2, 0, 20, 2, 200, 2, 1), true);
        insert(4_100L, summary(0, 0, 5, 0, 50, 0, 0), true);

        ObservationTrendReport report = service.trend(
                SCENE_ID, 0L, 6_000L, 2_000L, 100);

        assertEquals(3, report.getSnapshotCount());
        assertTrue(report.isDataComplete());
        assertEquals(2, report.getPoints().size());

        ObservationTrendReport.TrendPoint first = report.getPoints().get(0);
        assertEquals(0L, first.getBucketStartMillis());
        assertEquals(2, first.getSnapshotCount());
        assertEquals(2, first.getLatest().getConfirmedDuplicateCount());
        assertEquals(2, first.getMaxConfirmedDuplicateCount());
        assertEquals(1, first.getMaxDuplicateRiskCount());
        assertEquals(20, first.getMaxEstimatedSkippedIdCount());
        assertEquals(2, first.getMaxStalledSlotCount());
        assertEquals(200, first.getMaxRecoveryLatencyMillis());
        assertEquals(2, first.getMaxCapacityWarningCount());
        assertEquals(1, first.getMaxCapacityCriticalCount());

        ObservationTrendReport.TrendPoint second = report.getPoints().get(1);
        assertEquals(4_000L, second.getBucketStartMillis());
        assertEquals(1, second.getSnapshotCount());
        assertEquals(0, second.getLatest().getConfirmedDuplicateCount());
    }

    /**
     * 桶内必须同时保留 last 和 max。
     *
     * <p>瞬时风险可能被后续恢复掩盖。如果趋势只保存最后一条，值班看到
     * “当前为 0”却无法知道该分钟内是否出现过 5 个疑似重复。</p>
     */
    @Test
    public void shouldKeepPeakAndLatestSeparately() {
        insert(1_000L, summary(5, 5, 500, 5, 500, 5, 5), true);
        insert(1_500L, summary(0, 0, 0, 0, 0, 0, 0), true);

        ObservationTrendReport.TrendPoint point = service.trend(
                SCENE_ID, 0L, 2_000L, 2_000L, 100).getPoints().get(0);

        assertEquals(0, point.getLatest().getConfirmedDuplicateCount());
        assertEquals(5, point.getMaxConfirmedDuplicateCount());
        assertEquals(500, point.getMaxEstimatedSkippedIdCount());
    }

    /**
     * dataComplete=false 表示趋势证据不完整。
     *
     * <p>它不能被解释为“没有风险”。控制台必须显式展示该标记，避免
     * 对账、故障切换或恢复历史缺失时，空指标被误读为健康。</p>
     */
    @Test
    public void shouldMarkTrendIncompleteWhenAnyHistoryIsMissing() {
        insert(1_000L, summary(0, 0, 0, 0, 0, 0, 0), true);
        insert(1_100L, summary(0, 0, 0, 0, 0, 0, 0), false);

        ObservationTrendReport report = service.trend(
                SCENE_ID, 0L, 2_000L, 2_000L, 100);

        assertFalse(report.isDataComplete());
    }

    /** 无快照时必须保持 dataComplete=true 和空点列表，不能伪造零点。 */
    @Test
    public void shouldReturnEmptyPointsWithoutFabricatingZeroMetrics() {
        ObservationTrendReport report = service.trend(
                SCENE_ID, 0L, 2_000L, 2_000L, 100);

        assertEquals(0, report.getSnapshotCount());
        assertTrue(report.isDataComplete());
        assertEquals(0, report.getPoints().size());
    }

    /** 查询参数边界必须在读取存储前完成校验。 */
    @Test
    public void shouldRejectInvalidTrendQuery() {
        try {
            service.trend(SCENE_ID, 1_000L, 1_000L, 2_000L, 100);
            fail("empty time window must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            service.trend(SCENE_ID, 0L, 1_000L, 0L, 100);
            fail("non-positive bucket must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            service.trend(SCENE_ID, 0L, 1_000L, 100L, 0);
            fail("invalid limit must be rejected");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    private void insert(long capturedAtMillis,
                        ObservationReport.Summary summary,
                        boolean evidenceComplete) {
        ObservationReport report = new ObservationReport(
                capturedAtMillis,
                SCENE_ID,
                100,
                1,
                1,
                evidenceComplete,
                evidenceComplete,
                evidenceComplete,
                summary,
                Collections.<ObservationReport.DuplicateFinding>emptyList(),
                Collections.<ObservationReport.SkipFinding>emptyList(),
                Collections.<ObservationReport.StallFinding>emptyList(),
                Collections.<ObservationReport.RecoveryFinding>emptyList(),
                Collections.<ObservationReport.CapacityFinding>emptyList());
        assertTrue(store.insert(ObservationSnapshot.fromReport(
                "snapshot-" + capturedAtMillis, report)));
    }

    private static ObservationReport.Summary summary(int confirmed,
                                                     int risk,
                                                     int skipped,
                                                     int stalled,
                                                     long recoveryLatency,
                                                     int warning,
                                                     int critical) {
        return new ObservationReport.Summary(
                confirmed, risk, 1, skipped, stalled, 0, 0,
                recoveryLatency, warning, critical);
    }
}
