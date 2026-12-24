package com.meepio.middleware.aegis.id.core.reconcile.business;

import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 内存业务抽样对账报告存储的行为测试。
 *
 * <p>重点验证历史报告不会因为服务内重复写入而重复出现，以及容量满时
 * 淘汰最旧报告的安全行为。虽然生产应使用 DB 存储，内存实现的排序、
 * 过滤和容量语义仍是管理控制台兼容行为的一部分。</p>
 */
public class InMemoryBusinessIdSampleReportStoreTest {

    @Test
    public void shouldRecordGetAndListReports() {
        InMemoryBusinessIdSampleReportStore store =
                new InMemoryBusinessIdSampleReportStore(10);
        BusinessIdSampleReport first = report("report-001", "order", 100L);
        BusinessIdSampleReport second = report("report-002", "payment", 200L);
        store.record(first);
        store.record(second);

        BusinessIdSampleReport loaded = store.get("report-001");
        assertEquals("order", loaded.getSceneId());
        assertEquals(1, loaded.getIssueCount());
        assertEquals(1, loaded.getWarnCount());
        assertEquals(0, loaded.getCriticalCount());

        List<BusinessIdSampleReport> all = store.list(10, null);
        assertEquals(2, all.size());
        assertEquals("report-002", all.get(0).getReportId());
        assertEquals("report-001", all.get(1).getReportId());

        List<BusinessIdSampleReport> orderOnly = store.list(10, "order");
        assertEquals(1, orderOnly.size());
        assertEquals("report-001", orderOnly.get(0).getReportId());
        assertNull(store.get("missing"));
    }

    @Test
    public void shouldReplaceSameReportIdInsteadOfDuplicatingHistory() {
        InMemoryBusinessIdSampleReportStore store =
                new InMemoryBusinessIdSampleReportStore(10);
        store.record(report("report-001", "order", 100L));
        store.record(report("report-001", "order", 200L));

        List<BusinessIdSampleReport> reports = store.list(10, null);
        assertEquals(1, reports.size());
        assertEquals(200L, reports.get(0).getCheckedAtMillis());
    }

    @Test
    public void shouldEvictOldestReportWhenCapacityReached() {
        InMemoryBusinessIdSampleReportStore store =
                new InMemoryBusinessIdSampleReportStore(2);
        store.record(report("report-001", "order", 100L));
        store.record(report("report-002", "order", 200L));
        store.record(report("report-003", "order", 300L));

        List<BusinessIdSampleReport> reports = store.list(10, null);
        assertEquals(2, reports.size());
        assertEquals("report-003", reports.get(0).getReportId());
        assertEquals("report-002", reports.get(1).getReportId());
        assertNull(store.get("report-001"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldRejectReportWithoutId() {
        new InMemoryBusinessIdSampleReportStore(10)
                .record(report(null, "order", 100L));
    }

    @Test(expected = IllegalArgumentException.class)
    public void shouldRejectInvalidListLimit() {
        new InMemoryBusinessIdSampleReportStore(10).list(0, null);
    }

    /** 构造带一条 WARN 差异的报告，覆盖 issue 顺序和统计字段。 */
    private static BusinessIdSampleReport report(String reportId, String sceneId,
                                                  long checkedAtMillis) {
        return new BusinessIdSampleReport(reportId, sceneId,
                IdMode.UNIQUE_TREND, "test-source", 1, checkedAtMillis,
                Arrays.asList(new ReconciliationIssue(
                        "BUSINESS_SAMPLE_LIMIT", ReconciliationSeverity.WARN,
                        "sample limit reached", "100", "100")));
    }
}
