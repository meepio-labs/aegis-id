package com.meepio.middleware.aegis.id.admin.incident;

import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理事件服务的协议测试。
 *
 * <p>本测试不关心 HTTP 或 SQL 细节，专注验证事件中心的四个安全不变量：</p>
 * <ol>
 *   <li>同一份 CRITICAL 对账报告重放必须复用同一事件；</li>
 *   <li>恢复建议按 DB 权威、Redis 执行态、其他异常的优先级收敛；</li>
 *   <li>外部工单是 best-effort，失败不能影响事件落库；</li>
 *   <li>事件状态机只能按 OPEN -> PROCESSING -> CLOSED 推进。</li>
 * </ol>
 */
public class AdminIncidentServiceTest {

    /** 内存存储容量足够本测试使用；容量行为由存储测试单独覆盖。 */
    private InMemoryAdminIncidentStore store;

    /** 外部工单发布器 mock；用于验证 best-effort 语义。 */
    private AdminIncidentTicketPublisher ticketPublisher;

    /** 被测事件服务。 */
    private AdminIncidentService service;

    @Before
    public void setUp() {
        store = new InMemoryAdminIncidentStore(100);
        ticketPublisher = mock(AdminIncidentTicketPublisher.class);
        service = new AdminIncidentService(store, ticketPublisher);
    }

    @Test
    public void shouldCreateIdempotentP0IncidentWithRedisRecommendation() {
        ReconciliationReport report = criticalReport(1000L,
                "REDIS_EPOCH_ROLLBACK", "OTHER_CRITICAL");
        when(ticketPublisher.publish(Mockito.any(AdminIncidentRecord.class)))
                .thenReturn(new AdminIncidentTicket("OPS-001", "https://ops/1"));

        AdminIncidentRecord first = service.createFromCriticalReport(report, 2000L);
        AdminIncidentRecord replay = service.createFromCriticalReport(report, 3000L);

        assertEquals(first.getEventId(), replay.getEventId());
        assertEquals(AdminIncidentSeverity.P0, first.getSeverity());
        assertEquals(AdminIncidentStatus.OPEN, first.getStatus());
        assertEquals(Arrays.asList("REDIS_EPOCH_ROLLBACK", "OTHER_CRITICAL"),
                first.getCriticalCodes());
        assertEquals(AdminIncidentService.RECOMMEND_PROMOTE_DB_ONLY,
                first.getRecommendedApprovalType());
        assertEquals("OPS-001", replay.getTicketId());
        assertEquals(AdminIncidentTicketStatus.LINKED, replay.getTicketStatus());
        verify(ticketPublisher, times(1)).publish(
                any(AdminIncidentRecord.class));
    }

    @Test
    public void shouldPreferManualReviewWhenDbAuthorityIsBroken() {
        AdminIncidentRecord record = service.createFromCriticalReport(
                criticalReport(1000L, "REDIS_ALLOC_MISSING", "DB_RANGE_OVERLAP"),
                2000L);

        assertEquals(AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                record.getRecommendedApprovalType());
        assertTrue(record.getRecommendationReason().contains(
                "DB authority invariant is broken"));
    }

    @Test
    public void shouldRecommendResumeForOtherCriticalIssues() {
        AdminIncidentRecord record = service.createFromCriticalReport(
                criticalReport(1000L, "JVM_OBSERVATION_INCONSISTENT"), 2000L);

        assertEquals(AdminIncidentService.RECOMMEND_RESUME_SLOT,
                record.getRecommendedApprovalType());
    }

    /**
     * 通用创建入口必须保留事件中心最关键的两个安全属性：
     * sourceType 可区分告警来源；同一 sourceFingerprint 重放必须复用事件。
     *
     * <p>观测告警、后续路由探测等来源都会通过该方法进入事件中心。如果
     * 幂等键失效，一次告警重试就可能产生多条 P0 事件，值班会误判故障
     * 范围；如果 sourceType 丢失，事后也无法区分对账事件和观测告警。</p>
     */
    @Test
    public void shouldCreateGenericIncidentIdempotently() {
        AdminIncidentCreationRequest request =
                new AdminIncidentCreationRequest(
                        "OBSERVATION_ALERT",
                        "observation-alert-fingerprint-001",
                        "order",
                        3,
                        AdminIncidentSeverity.P1,
                        Arrays.asList("OBS_CAPACITY_CRITICAL"),
                        "Observation alert on order/3",
                        "authorized capacity is over critical threshold",
                        AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                        "Confirm slot capacity and create a new scene or epoch");

        AdminIncidentRecord first = service.create(request, 2000L);
        AdminIncidentRecord replay = service.create(request, 3000L);

        assertEquals(first.getEventId(), replay.getEventId());
        assertEquals("OBSERVATION_ALERT", first.getSourceType());
        assertEquals("observation-alert-fingerprint-001",
                first.getSourceFingerprint());
        assertEquals("order", first.getSceneId());
        assertEquals(3, first.getSlotId());
        assertEquals(AdminIncidentSeverity.P1, first.getSeverity());
        assertEquals(Arrays.asList("OBS_CAPACITY_CRITICAL"),
                first.getCriticalCodes());
        assertEquals(AdminIncidentStatus.OPEN, first.getStatus());
    }

    @Test
    public void shouldKeepIncidentWhenTicketPublisherFailsAndRetryLater() {
        ReconciliationReport report = criticalReport(1000L, "REDIS_ALLOC_MISSING");
        when(ticketPublisher.publish(Mockito.any(AdminIncidentRecord.class)))
                .thenThrow(new IllegalStateException("ticket endpoint unavailable"))
                .thenReturn(new AdminIncidentTicket("OPS-002", null));

        AdminIncidentRecord failed = service.createFromCriticalReport(report, 2000L);
        assertEquals(AdminIncidentStatus.OPEN, failed.getStatus());
        assertEquals(AdminIncidentTicketStatus.FAILED,
                failed.getTicketStatus());
        assertEquals("ticket endpoint unavailable", failed.getTicketError());
        assertNull(failed.getTicketId());

        AdminIncidentRecord retried = service.createFromCriticalReport(report, 3000L);
        assertEquals(AdminIncidentTicketStatus.LINKED, retried.getTicketStatus());
        assertEquals("OPS-002", retried.getTicketId());
        assertNull(retried.getTicketError());
        verify(ticketPublisher, times(2)).publish(Mockito.any(
                AdminIncidentRecord.class));
    }

    @Test
    public void shouldNotCreateTicketForClosedIncident() {
        ReconciliationReport report = criticalReport(1000L, "REDIS_ALLOC_MISSING");
        when(ticketPublisher.publish(Mockito.any(AdminIncidentRecord.class)))
                .thenReturn(new AdminIncidentTicket("OPS-003", null));
        AdminIncidentRecord created = service.createFromCriticalReport(report, 2000L);
        service.close(created.getEventId(), 3000L);

        AdminIncidentRecord replay = service.createFromCriticalReport(report, 4000L);

        assertEquals(AdminIncidentStatus.CLOSED, replay.getStatus());
        assertEquals("OPS-003", replay.getTicketId());
        verify(ticketPublisher, times(1)).publish(
                any(AdminIncidentRecord.class));
    }

    @Test
    public void shouldCompleteIncidentLifecycleAndRejectInvalidTransitions() {
        AdminIncidentRecord record = service.createFromCriticalReport(
                criticalReport(1000L, "REDIS_ALLOC_MISSING"), 2000L);

        AdminIncidentRecord processing = service.acknowledge(
                record.getEventId(), 3000L);
        assertEquals(AdminIncidentStatus.PROCESSING, processing.getStatus());

        try {
            service.acknowledge(record.getEventId(), 4000L);
            fail("PROCESSING incident cannot be acknowledged again");
        } catch (IllegalStateException expected) {
            assertEquals(AdminIncidentStatus.PROCESSING,
                    service.get(record.getEventId()).getStatus());
        }

        AdminIncidentRecord closed = service.close(record.getEventId(), 5000L);
        assertEquals(AdminIncidentStatus.CLOSED, closed.getStatus());
        try {
            service.close(record.getEventId(), 6000L);
            fail("CLOSED incident is terminal");
        } catch (IllegalStateException expected) {
            assertEquals(AdminIncidentStatus.CLOSED,
                    service.get(record.getEventId()).getStatus());
        }
    }

    @Test
    public void shouldRejectReportWithoutCriticalIssue() {
        ReconciliationReport report = new ReconciliationReport("order", 3, 1000L,
                Collections.singletonList(new ReconciliationIssue("OBSERVED_PENDING",
                        ReconciliationSeverity.WARN, "warn", "100", "100")));
        try {
            service.createFromCriticalReport(report, 2000L);
            fail("incident creation requires CRITICAL evidence");
        } catch (IllegalArgumentException expected) {
            assertEquals(0, store.list(new AdminIncidentQuery(10, null, null,
                    null, null)).size());
        }
    }

    @Test
    public void shouldUseInsertConflictAsIdempotentResult() {
        ReconciliationReport report = criticalReport(1000L, "REDIS_ALLOC_MISSING");
        AdminIncidentRecord record = service.createFromCriticalReport(report, 2000L);

        // 模拟并发控制面实例：第一个服务已插入，第二个服务的 insert 返回 false。
        // 服务层必须按来源指纹读取已有事件，而不是抛错或生成第二个事件。
        AdminIncidentStore conflictingStore = mock(AdminIncidentStore.class);
        when(conflictingStore.getBySourceFingerprint(record.getSourceFingerprint()))
                .thenReturn(record);
        when(conflictingStore.insert(Mockito.any(AdminIncidentRecord.class)))
                .thenReturn(false);
        AdminIncidentService concurrentService = new AdminIncidentService(
                conflictingStore, null);

        AdminIncidentRecord concurrent = concurrentService.createFromCriticalReport(
                report, 3000L);

        assertSame(record, concurrent);
    }

    /**
     * 构造带固定 checkedAt 的 CRITICAL 报告。
     *
     * <p>checkedAt 是当前来源指纹的组成部分；固定它可以在测试里明确证明
     * “同一份报告”重放，而不是依赖随机时间导致的偶然通过。</p>
     */
    private static ReconciliationReport criticalReport(long checkedAtMillis,
                                                       String... codes) {
        ReconciliationIssue[] issues = new ReconciliationIssue[codes.length];
        for (int i = 0; i < codes.length; i++) {
            issues[i] = new ReconciliationIssue(codes[i],
                    ReconciliationSeverity.CRITICAL, "critical", "expected",
                    "observed");
        }
        return new ReconciliationReport("order", 3, checkedAtMillis,
                Arrays.asList(issues));
    }
}
