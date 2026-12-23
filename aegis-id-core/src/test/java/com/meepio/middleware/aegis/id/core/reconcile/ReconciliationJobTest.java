package com.meepio.middleware.aegis.id.core.reconcile;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.segment.DefaultSegmentAllocator;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * ReconciliationJob 的执行记录与指标测试。
 *
 * <p>该测试关注控制面的“观测链路”，而不是对账规则本身：</p>
 * <ol>
 *   <li>对账成功后必须写入 SUCCESS 执行记录；</li>
 *   <li>执行异常必须写入 FAILED 记录，且不能中断后续目标；</li>
 *   <li>成功与失败都要回调指标，便于宿主接入 Prometheus 等系统；</li>
 *   <li>耗时和差异计数必须能从执行记录中还原。</li>
 * </ol>
 */
public class ReconciliationJobTest {

    @Test
    public void shouldStoreSuccessFailureAndEmitMetricsForEveryTarget() {
        InMemoryAegisIdService authority = prepareAuthority();
        InMemoryAtomicSegmentStore segmentStore = new InMemoryAtomicSegmentStore();
        // slot=3 读取正常，slot=4 模拟 Redis 状态读取失败，验证异常隔离。
        SegmentAllocator allocator = new FailingSlotAllocator(
                new DefaultSegmentAllocator(segmentStore));
        RangeGrant grant = authority.getRangeGrant("R-001");
        allocator.install(InstallSegmentCommand.first(grant, 1L, 1L));
        authority.markRangeInstalled("R-001");

        SegmentReconciler reconciler = new SegmentReconciler(authority, allocator);
        InMemoryReconciliationReportStore reportStore =
                new InMemoryReconciliationReportStore(10);
        RecordingMetrics metrics = new RecordingMetrics();
        RecordingListener listener = new RecordingListener();
        ReconciliationJob job = new ReconciliationJob(reconciler, listener,
                Arrays.asList(ReconciliationTarget.of("order", 3),
                        ReconciliationTarget.of("order", 4)),
                reportStore, metrics);

        job.run();

        List<ReconciliationExecutionRecord> records = reportStore.list(10, null, null, null);
        assertEquals(2, records.size());

        ReconciliationExecutionRecord success = reportStore.list(
                10, "order", 3, ReconciliationExecutionStatus.SUCCESS).get(0);
        assertEquals(ReconciliationExecutionStatus.SUCCESS, success.getStatus());
        assertEquals("order", success.getSceneId());
        assertEquals(3, success.getSlotId());
        assertTrue(success.isHealthy());
        assertEquals(0, success.getIssueCount());
        assertTrue(success.getDurationMillis() >= 0);
        assertTrue(success.getStartedAtMillis() <= success.getFinishedAtMillis());

        ReconciliationExecutionRecord failure = reportStore.list(
                10, "order", 4, ReconciliationExecutionStatus.FAILED).get(0);
        assertEquals(ReconciliationExecutionStatus.FAILED, failure.getStatus());
        assertEquals("order", failure.getSceneId());
        assertEquals(4, failure.getSlotId());
        assertFalse(failure.isHealthy());
        assertEquals(0, failure.getIssueCount());
        assertEquals("simulated redis state read failure", failure.getErrorMessage());
        assertTrue(failure.getDurationMillis() >= 0);

        assertEquals(1, listener.reports.size());
        assertEquals(1, listener.errors.size());
        assertEquals(1, metrics.successCount);
        assertEquals(1, metrics.failureCount);
        assertTrue(metrics.lastSuccessDuration >= 0);
        assertTrue(metrics.lastFailureDuration >= 0);
    }

    /** 准备一个健康 slot=3 的最小权威状态。 */
    private static InMemoryAegisIdService prepareAuthority() {
        InMemoryAegisIdService authority =
                new InMemoryAegisIdService(new AegisIdSettings());
        authority.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        authority.createSlot("order", 3, 1L, 1L, "redis-owner");
        authority.createSlot("order", 4, 1L, 1L, "redis-owner");
        authority.authorize("order", 3, "R-001", 100L,
                "redis-owner", "R-001:fingerprint");
        return authority;
    }

    /** 捕获指标回调，验证任务把成功和失败都输出到观测系统。 */
    private static final class RecordingMetrics implements ReconciliationMetrics {
        private int successCount;
        private int failureCount;
        private long lastSuccessDuration = -1L;
        private long lastFailureDuration = -1L;

        @Override
        public void success(ReconciliationReport report, long durationMillis) {
            successCount++;
            lastSuccessDuration = durationMillis;
        }

        @Override
        public void failure(String sceneId, int slotId, RuntimeException error,
                long durationMillis) {
            failureCount++;
            lastFailureDuration = durationMillis;
        }
    }

    /** 捕获告警回调，验证监听器分别收到报告和基础设施错误。 */
    private static final class RecordingListener implements ReconciliationAlertListener {
        private final List<ReconciliationReport> reports =
                new ArrayList<ReconciliationReport>();
        private final List<RuntimeException> errors =
                new ArrayList<RuntimeException>();

        @Override
        public void onReport(ReconciliationReport report) {
            reports.add(report);
        }

        @Override
        public void onError(String sceneId, int slotId, RuntimeException error) {
            errors.add(error);
        }
    }

    /** 模拟指定槽读取 Redis state 失败，其他槽保持正常行为。 */
    private static final class FailingSlotAllocator implements SegmentAllocator {
        private final SegmentAllocator delegate;

        private FailingSlotAllocator(SegmentAllocator delegate) {
            this.delegate = delegate;
        }

        @Override
        public Segment install(InstallSegmentCommand command) {
            return delegate.install(command);
        }

        @Override
        public Segment allocate(String sceneId, int slotId, long epoch, String rangeId,
                String allocId, int size, String requestFingerprint) {
            return delegate.allocate(sceneId, slotId, epoch, rangeId, allocId,
                    size, requestFingerprint);
        }

        @Override
        public Segment getAllocation(String sceneId, int slotId, String allocId) {
            return delegate.getAllocation(sceneId, slotId, allocId);
        }

        @Override
        public SegmentState getState(String sceneId, int slotId) {
            if (slotId == 4) {
                throw new AegisIdException("simulated redis state read failure");
            }
            return delegate.getState(sceneId, slotId);
        }
    }
}
