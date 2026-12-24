package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.admin.api.ReportExportRequest;
import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReport;
import com.meepio.middleware.aegis.id.core.reconcile.business.InMemoryBusinessIdSampleReportStore;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 报表导出服务测试。
 *
 * <p>使用同步 Executor 隔离线程调度，只验证任务协议本身：</p>
 * <ol>
 *   <li>提交前任务必须先持久化；</li>
 *   <li>执行时通过 CAS 推进状态；</li>
 *   <li>成功后内容可下载；</li>
 *   <li>数据源失败或线程池拒绝时任务进入 FAILED。</li>
 * </ol>
 */
public class ReportExportServiceTest {

    private static final String TOKEN_SOURCE = "LOCAL_TOKEN";

    private InMemoryReportExportStore store;
    private InMemoryBusinessIdSampleReportStore businessStore;
    private ReportExportService service;
    private AdminPrincipal principal;

    @Before
    public void setUp() {
        store = new InMemoryReportExportStore(100);
        businessStore = new InMemoryBusinessIdSampleReportStore(100);
        service = new ReportExportService(store, null, businessStore,
                directExecutor());
        principal = new AdminPrincipal("operator-001", "Operator",
                Collections.singleton(com.meepio.middleware.aegis.id.admin
                        .security.AdminRole.OPERATOR),
                TOKEN_SOURCE, Collections.<String, String>emptyMap());
    }

    /** 验证业务报告摘要导出成功后可下载，行数不包含 CSV 表头。 */
    @Test
    public void shouldExportBusinessSummary() {
        businessStore.record(report("report-001", 100L, issue()));
        businessStore.record(report("report-002", 200L));

        ReportExportTask task = service.submit(request(
                ReportExportType.BUSINESS_SUMMARY, null, null),
                principal);

        assertEquals(ReportExportStatus.SUCCESS, task.getStatus());
        assertEquals(2, task.getRowCount());
        String content = service.getContent(task.getTaskId());
        assertTrue(content.startsWith(
                "report_id,scene_id,scene_mode,source_name"));
        assertTrue(content.contains("report-001"));
        assertTrue(content.contains("UNIQUE_TREND"));
    }

    /** 验证单报告明细导出，并确保消息中的逗号和引号不会破坏 CSV。 */
    @Test
    public void shouldExportBusinessDetailWithCsvEscaping() {
        businessStore.record(report("report-001", 100L,
                new ReconciliationIssue("BUSINESS_ID_OUT_OF_RANGE",
                        ReconciliationSeverity.CRITICAL,
                        "duplicate, \"serious\" issue", "slot=3", "id=1")));

        ReportExportTask task = service.submit(request(
                ReportExportType.BUSINESS_DETAIL, "order", "report-001"),
                principal);

        assertEquals(ReportExportStatus.SUCCESS, task.getStatus());
        assertEquals(1, task.getRowCount());
        String content = service.getContent(task.getTaskId());
        assertTrue(content.contains("\"duplicate, \"\"serious\"\" issue\""));
    }

    /**
     * 验证生产观测报表导出。
     *
     * <p>这里使用真实 ObservationReportService 聚合一个空场景，保证导出
     * 链路调用的是线上同一个报表口径，而不是测试中另造一份 JSON。</p>
     */
    @Test
    public void shouldExportObservationReportHeader() {
        AegisIdService idService = mock(AegisIdService.class);
        when(idService.getScene("order")).thenReturn(new Scene("order",
                IdMode.UNIQUE_TREND, IdLayout.V1_SLOT8_SEQ55, 0L,
                "order-app"));
        when(idService.listSlots("order")).thenReturn(Collections.emptyList());
        ReportExportService observationService = new ReportExportService(
                store,
                new ObservationReportService(idService, null, null, null,
                        new AdminConsoleProperties()),
                businessStore, directExecutor());

        ReportExportTask task = observationService.submit(request(
                ReportExportType.OBSERVATION, "order", null), principal);

        assertEquals(ReportExportStatus.SUCCESS, task.getStatus());
        assertEquals(0, task.getRowCount());
        assertTrue(observationService.getContent(task.getTaskId())
                .startsWith("section,scene_id,slot_id,severity"));
    }

    /** 验证目标报告不存在时任务显式 FAILED，而不是返回半成品 CSV。 */
    @Test
    public void shouldMarkTaskFailedWhenTargetReportIsMissing() {
        ReportExportTask task = service.submit(request(
                ReportExportType.BUSINESS_DETAIL, "order", "missing-report"),
                principal);

        assertEquals(ReportExportStatus.FAILED, task.getStatus());
        assertTrue(task.getErrorMessage().contains(
                "business reconciliation report not found"));
        assertNull(service.getContent(task.getTaskId()));
    }

    /**
     * 验证线程池拒绝时任务必须落为 FAILED。
     *
     * <p>如果只抛异常而不更新任务，列表中会长期留下 PENDING，值班无法
     * 区分“排队中”和“根本没有被线程池接收”。</p>
     */
    @Test
    public void shouldMarkTaskFailedWhenExecutorRejects() {
        ReportExportService rejectingService = new ReportExportService(
                store, null, businessStore, rejectingExecutor());

        try {
            rejectingService.submit(request(
                    ReportExportType.BUSINESS_SUMMARY, null, null),
                    principal);
            fail("rejected execution must be surfaced to caller");
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains(
                    "report export executor rejected task"));
        }

        assertEquals(1, service.list(10).size());
        ReportExportTask task = service.list(10).get(0);
        assertEquals(ReportExportStatus.FAILED, task.getStatus());
        assertTrue(task.getErrorMessage().contains(
                "export executor rejected task"));
    }

    private static Executor directExecutor() {
        return new Executor() {
            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
    }

    private static Executor rejectingExecutor() {
        return new Executor() {
            @Override
            public void execute(Runnable command) {
                throw new RejectedExecutionException("pool is full");
            }
        };
    }

    private static ReportExportRequest request(ReportExportType type,
            String sceneId, String targetReportId) {
        ReportExportRequest request = new ReportExportRequest();
        request.setType(type);
        request.setSceneId(sceneId);
        request.setTargetReportId(targetReportId);
        request.setHistoryLimit(100);
        request.setReason("audit ticket");
        return request;
    }

    private static BusinessIdSampleReport report(String reportId,
            long checkedAt, ReconciliationIssue... issues) {
        return new BusinessIdSampleReport(reportId, "order",
                IdMode.UNIQUE_TREND, "order-db", 10, checkedAt,
                issues == null || issues.length == 0
                        ? Collections.<ReconciliationIssue>emptyList()
                        : Arrays.asList(issues));
    }

    private static ReconciliationIssue issue() {
        return new ReconciliationIssue("SAMPLE_INFO",
                ReconciliationSeverity.INFO, "sample checked", "slot=3",
                "ok");
    }
}
