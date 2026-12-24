package com.meepio.middleware.aegis.id.core.reconcile.business;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.service.InMemoryAegisIdService;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 业务 ID 采样对账器的语义测试。
 *
 * <p>测试重点是“平台状态能否解释业务样本”，而不是 Redis / MySQL 的网络
 * 行为。因此所有平台观测均使用内存权威构造；业务样本由一个固定 Reader
 * 提供，便于精确控制边界和异常数据。</p>
 */
public class BusinessIdSampleReconcilerTest {

    @Test
    public void shouldReportHealthyWhenUniqueTrendSamplesAreExplained() {
        InMemoryAegisIdService service = uniqueTrendService();
        FixedReader reader = new FixedReader("order-db", Arrays.asList(
                new BusinessIdSample("order", "order-001", 3L << 55, 1L),
                new BusinessIdSample("order", "order-002", (3L << 55) | 1L, 2L)));
        BusinessIdSampleReconciler reconciler =
                new BusinessIdSampleReconciler(service, reader, null);

        BusinessIdSampleReport report = reconciler.reconcile("order", 100);

        assertEquals("order", report.getSceneId());
        assertEquals(IdMode.UNIQUE_TREND, report.getMode());
        assertEquals("order-db", report.getSourceName());
        assertEquals(2, report.getSampleCount());
        assertTrue(report.getIssues().isEmpty());
        assertTrue(report.isHealthy());
        assertFalse(report.hasCritical());
    }

    @Test
    public void shouldReportCriticalWhenAllocObservationIsMissing() {
        InMemoryAegisIdService service = uniqueTrendService(false);
        FixedReader reader = new FixedReader("order-db", Collections.singletonList(
                new BusinessIdSample("order", "order-001", 3L << 55, 1L)));
        BusinessIdSampleReconciler reconciler =
                new BusinessIdSampleReconciler(service, reader, null);

        BusinessIdSampleReport report = reconciler.reconcile("order", 100);
        ReconciliationIssue issue = findIssue(report,
                "BUSINESS_ID_MISSING_ALLOC_OBSERVATION");

        assertEquals(ReconciliationSeverity.CRITICAL, issue.getSeverity());
        assertFalse(report.isHealthy());
        assertTrue(report.hasCritical());
    }

    @Test
    public void shouldReportWarnWhenOnlyUncertainAllocCoversSample() {
        InMemoryAegisIdService service = uniqueTrendService(false);
        service.recordAllocation(new AllocObservation("A-UNCERTAIN", "order", 3, 1L,
                "R-001", 0L, 40L, "jvm-1", "A-UNCERTAIN:jvm-1",
                AllocStatus.UNCERTAIN));
        FixedReader reader = new FixedReader("order-db", Collections.singletonList(
                new BusinessIdSample("order", "order-001", 3L << 55, 1L)));
        BusinessIdSampleReconciler reconciler =
                new BusinessIdSampleReconciler(service, reader, null);

        BusinessIdSampleReport report = reconciler.reconcile("order", 100);

        assertEquals(ReconciliationSeverity.WARN, findIssue(report,
                "BUSINESS_ALLOC_STATUS_UNCERTAIN").getSeverity());
        assertFalse(report.isHealthy());
        assertFalse(report.hasCritical());
    }

    @Test
    public void shouldReportDuplicateAndExceedsAuthorizedEnd() {
        InMemoryAegisIdService service = uniqueTrendService();
        FixedReader reader = new FixedReader("order-db", Arrays.asList(
                new BusinessIdSample("order", "order-001", 3L << 55, 1L),
                new BusinessIdSample("order", "order-002", 3L << 55, 2L),
                new BusinessIdSample("order", "order-003", (3L << 55) | 150L, 3L)));
        BusinessIdSampleReconciler reconciler =
                new BusinessIdSampleReconciler(service, reader, null);

        BusinessIdSampleReport report = reconciler.reconcile("order", 100);

        assertEquals(ReconciliationSeverity.CRITICAL, findIssue(report,
                "BUSINESS_DUPLICATE_ID").getSeverity());
        assertEquals(ReconciliationSeverity.CRITICAL, findIssue(report,
                "BUSINESS_SEQUENCE_EXCEEDS_AUTHORIZED_END").getSeverity());
        assertTrue(report.hasCritical());
    }

    @Test
    public void shouldRejectReaderThatIgnoresSampleLimit() {
        InMemoryAegisIdService service = uniqueTrendService();
        FixedReader reader = new FixedReader("order-db", Arrays.asList(
                new BusinessIdSample("order", "order-001", 3L << 55, 1L),
                new BusinessIdSample("order", "order-002", (3L << 55) | 1L, 2L)));
        BusinessIdSampleReconciler reconciler =
                new BusinessIdSampleReconciler(service, reader, null);

        try {
            reconciler.reconcile("order", 1);
            fail("reader returning more rows than limit must be rejected");
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains(
                    "business sample reader returned more than limit"));
        }
    }

    @Test
    public void shouldRejectStrictModeWithoutStrictService() {
        FixedSceneService service = new FixedSceneService(new Scene("invoice",
                IdMode.STRICT_CONTIGUOUS, IdLayout.V1_SLOT8_SEQ55, 0L, "invoice-app"));
        FixedReader reader = new FixedReader("invoice-db", Collections.singletonList(
                new BusinessIdSample("invoice", "invoice-001", 0L, 1L)));
        BusinessIdSampleReconciler reconciler =
                new BusinessIdSampleReconciler(service, reader, null);

        try {
            reconciler.reconcile("invoice", 100);
            fail("STRICT_CONTIGUOUS reconciliation requires strict service");
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains(
                    "STRICT_CONTIGUOUS business reconciliation requires"));
        }
    }

    @Test
    public void shouldReportHealthyForStrictSamplesWithinCurrentSequence() {
        Scene scene = new Scene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "invoice-app");
        FixedSceneService service = new FixedSceneService(scene);
        FixedReader reader = new FixedReader("invoice-db", Arrays.asList(
                new BusinessIdSample("invoice", "invoice-001", 0L, 1L),
                new BusinessIdSample("invoice", "invoice-002", 1L, 2L)));
        BusinessIdSampleReconciler reconciler = new BusinessIdSampleReconciler(
                service, reader, new FixedStrictService(2L));

        BusinessIdSampleReport report = reconciler.reconcile("invoice", 100);

        assertTrue(report.isHealthy());
        assertFalse(report.hasCritical());
    }

    @Test
    public void shouldReportCriticalWhenStrictSampleUsesNonZeroSlot() {
        Scene scene = new Scene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "invoice-app");
        FixedSceneService service = new FixedSceneService(scene);
        FixedReader reader = new FixedReader("invoice-db", Collections.singletonList(
                new BusinessIdSample("invoice", "invoice-001", 1L << 55, 1L)));
        BusinessIdSampleReconciler reconciler = new BusinessIdSampleReconciler(
                service, reader, new FixedStrictService(2L));

        BusinessIdSampleReport report = reconciler.reconcile("invoice", 100);

        assertEquals(ReconciliationSeverity.CRITICAL, findIssue(report,
                "BUSINESS_STRICT_SLOT_NOT_ZERO").getSeverity());
        assertTrue(report.hasCritical());
    }

    /**
     * 构造一个可解释的 UNIQUE_TREND 平台状态。
     *
     * <p>执行状态：</p>
     * <ol>
     *   <li>创建 order 场景与 slot=3；</li>
     *   <li>DB 授权 [0,100) 并标记 INSTALLED；</li>
     *   <li>Redis/JVM 观测记录 [0,40)，状态 OBSERVED。</li>
     * </ol>
     */
    private static InMemoryAegisIdService uniqueTrendService() {
        return uniqueTrendService(true);
    }

    private static InMemoryAegisIdService uniqueTrendService(
            boolean recordObservedAllocation) {
        InMemoryAegisIdService service = new InMemoryAegisIdService(
                new AegisIdSettings());
        service.createScene("order", IdMode.UNIQUE_TREND,
                IdLayout.V1_SLOT8_SEQ55, 0L, "order-app");
        service.createSlot("order", 3, 1L, 1L, "redis-owner");
        RangeGrant grant = service.authorize("order", 3, "R-001", 100L,
                "redis-owner", "R-001:redis-owner");
        service.markRangeInstalled(grant.getRangeId());
        if (recordObservedAllocation) {
            service.recordAllocation(new AllocObservation("A-001", "order", 3, 1L,
                    "R-001", 0L, 40L, "jvm-1"));
        }
        return service;
    }

    private static ReconciliationIssue findIssue(BusinessIdSampleReport report,
                                                 String code) {
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getCode().equals(code)) {
                return issue;
            }
        }
        throw new AssertionError("issue not found: " + code);
    }

    /** 固定业务样本 Reader，用于精确构造业务侧观测。 */
    private static final class FixedReader implements BusinessIdSampleReader {
        private final String sourceName;
        private final List<BusinessIdSample> samples;

        private FixedReader(String sourceName, List<BusinessIdSample> samples) {
            this.sourceName = sourceName;
            this.samples = samples;
        }

        @Override
        public String sourceName() {
            return sourceName;
        }

        @Override
        public List<BusinessIdSample> readSamples(String sceneId, int limit) {
            return new ArrayList<BusinessIdSample>(samples);
        }
    }

    /** 固定严格序列服务，只返回测试需要的 currentSeq。 */
    private static final class FixedStrictService
            implements StrictContiguousIdService {
        private final long currentSeq;

        private FixedStrictService(long currentSeq) {
            this.currentSeq = currentSeq;
        }

        @Override
        public long nextId(String sceneId) {
            throw new UnsupportedOperationException("business reconcile test");
        }

        @Override
        public Scene getScene(String sceneId) {
            throw new UnsupportedOperationException("business reconcile test");
        }

        @Override
        public StrictSequenceState getSequence(String sceneId) {
            return new StrictSequenceState(sceneId, currentSeq,
                    IdLayout.V1_SLOT8_SEQ55.maxSequence(),
                    StrictSequenceStatus.ACTIVE);
        }

        @Override
        public void closeScene(String sceneId) {
            throw new UnsupportedOperationException("business reconcile test");
        }
    }

    /**
     * 固定场景服务。
     *
     * <p>InMemoryAegisIdService 目前按架构约定拒绝创建 STRICT_CONTIGUOUS
     * 场景。业务采样对账只读取契约和严格序列状态，因此这里提供一个只读
     * 固定场景，避免测试绕过“严格模式必须独立链路”的产品约束。</p>
     */
    private static final class FixedSceneService implements AegisIdService {
        private final Scene scene;

        private FixedSceneService(Scene scene) {
            this.scene = scene;
        }

        @Override
        public Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                                 long initialLocalSeq, String ownerApp) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public SlotState createSlot(String sceneId, int slotId, long epoch,
                                    long routeVersion, String owner) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public RangeGrant authorize(String sceneId, int slotId, String rangeId,
                                    long size, String owner,
                                    String requestFingerprint) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public AllocObservation allocate(String sceneId, int slotId, String allocId,
                                         int size, String consumer) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public long nextId(String sceneId, int slotId) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public void freezeSlot(String sceneId, int slotId) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public void resumeSlot(String sceneId, int slotId) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public SlotState promoteEpochToDbOnly(String sceneId, int slotId,
                                               long expectedEpoch,
                                               long safeAuthorizedEnd,
                                               String operator, String reason) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                                                long expectedEpoch,
                                                long expectedRouteVersion,
                                                String newRedisBucket,
                                                String operator, String reason) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public void closeScene(String sceneId) {
            throw new UnsupportedOperationException("read-only fixture");
        }

        @Override
        public Scene getScene(String sceneId) {
            return scene;
        }

        @Override
        public List<Scene> listScenes(SceneQuery query) {
            return Collections.singletonList(scene);
        }

        @Override
        public List<SlotState> listSlots(String sceneId) {
            return Collections.emptyList();
        }

        @Override
        public SlotState getSlotState(String sceneId, int slotId) {
            return null;
        }

        @Override
        public RangeGrant getRangeGrant(String rangeId) {
            return null;
        }

        @Override
        public AllocObservation getAllocObservation(String allocId) {
            return null;
        }

        @Override
        public List<RangeGrant> listRangeGrants(String sceneId) {
            return Collections.emptyList();
        }

        @Override
        public List<AllocObservation> listAllocObservations(String sceneId) {
            return Collections.emptyList();
        }
    }
}
