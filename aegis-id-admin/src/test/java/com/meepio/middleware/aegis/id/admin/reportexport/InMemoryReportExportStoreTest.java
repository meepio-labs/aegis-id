package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.junit.Before;
import org.junit.Test;

import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 内存报表导出存储测试。
 *
 * <p>内存实现虽然只用于演示和测试，但必须和 DB 实现保持同一套状态机
 * 语义。否则本地验证通过、生产持久化后行为变化，会让故障复盘更难。</p>
 */
public class InMemoryReportExportStoreTest {

    private InMemoryReportExportStore store;

    @Before
    public void setUp() {
        store = new InMemoryReportExportStore(10);
    }

    /**
     * 验证任务必须按 PENDING -> RUNNING -> SUCCESS 推进。
     *
     * <p>跳过 RUNNING 或重复执行同一个任务都必须失败，防止半成品内容
     * 被写成 SUCCESS，也防止终态任务被后台线程二次覆盖。</p>
     */
    @Test
    public void shouldAdvancePendingRunningSuccessWithCas() {
        store.create(task("task-001", 100L));

        assertTrue(store.markRunning("task-001", 200L));
        assertFalse(store.markRunning("task-001", 201L));
        assertTrue(store.complete("task-001", "csv", 1, 300L));
        assertFalse(store.complete("task-001", "csv-again", 2, 301L));
        assertFalse(store.fail("task-001", "late failure", 302L));

        ReportExportTask task = store.get("task-001");
        assertEquals(ReportExportStatus.SUCCESS, task.getStatus());
        assertEquals(1, task.getRowCount());
        assertEquals(300L, task.getUpdatedAtMillis());
        assertEquals("csv", store.getContent("task-001"));
    }

    /** 验证 RUNNING / PENDING 可以失败，SUCCESS 终态不可覆盖。 */
    @Test
    public void shouldFailOnlyNonTerminalTask() {
        store.create(task("task-001", 100L));
        store.markRunning("task-001", 200L);
        assertTrue(store.fail("task-001", "source unavailable", 300L));
        assertFalse(store.fail("task-001", "retry", 301L));
        assertNull(store.getContent("task-001"));

        assertEquals(ReportExportStatus.FAILED, store.get("task-001")
                .getStatus());
        assertEquals("source unavailable", store.get("task-001")
                .getErrorMessage());
    }

    /**
     * 验证容量满时显式失败。
     *
     * <p>导出任务是审计证据，不能为了接纳新任务静默淘汰历史记录。</p>
     */
    @Test
    public void shouldRejectCreateWhenCapacityIsFull() {
        InMemoryReportExportStore limited = new InMemoryReportExportStore(1);
        limited.create(task("task-001", 100L));

        try {
            limited.create(task("task-002", 200L));
            fail("capacity must be enforced");
        } catch (AegisIdException expected) {
            assertTrue(expected.getMessage().contains("store is full"));
        }
        assertEquals(1, limited.list(10).size());
    }

    /** 验证列表按创建时间倒序，且返回副本避免调用方污染内部状态。 */
    @Test
    public void shouldListLatestFirstAndReturnCopies() {
        store.create(task("task-001", 100L));
        store.create(task("task-002", 300L));
        store.create(task("task-003", 200L));

        List<ReportExportTask> tasks = store.list(2);
        assertEquals(2, tasks.size());
        assertEquals("task-002", tasks.get(0).getTaskId());
        assertEquals("task-003", tasks.get(1).getTaskId());

        tasks.get(0).setStatus(ReportExportStatus.FAILED);
        assertEquals(ReportExportStatus.PENDING,
                store.get("task-002").getStatus());
    }

    /**
     * 验证留存清理只删除超过 cutoff 的终态任务。
     *
     * <p>PENDING / RUNNING 即使很旧也不能删除；它们可能是进程重启后的
     * 未决任务，必须保留给人工或恢复流程解释。</p>
     */
    @Test
    public void shouldDeleteOnlyTerminalTasksOlderThanCutoff() {
        store.create(task("old-success", 100L));
        store.markRunning("old-success", 101L);
        store.complete("old-success", "csv", 1, 102L);

        store.create(task("old-failed", 150L));
        store.markRunning("old-failed", 151L);
        store.fail("old-failed", "failed", 152L);

        store.create(task("old-pending", 180L));
        store.create(task("new-success", 300L));
        store.markRunning("new-success", 301L);
        store.complete("new-success", "csv", 1, 302L);

        assertEquals(2, store.deleteTerminalOlderThan(200L));
        assertNull(store.get("old-success"));
        assertNull(store.get("old-failed"));
        assertEquals(ReportExportStatus.PENDING,
                store.get("old-pending").getStatus());
        assertEquals(ReportExportStatus.SUCCESS,
                store.get("new-success").getStatus());
    }

    private static ReportExportTask task(String taskId, long createdAt) {
        ReportExportTask task = new ReportExportTask();
        task.setTaskId(taskId);
        task.setType(ReportExportType.BUSINESS_SUMMARY);
        task.setSceneId("order");
        task.setHistoryLimit(100);
        task.setRequesterId("operator-001");
        task.setRequesterSource("LOCAL_TOKEN");
        task.setReason("audit ticket");
        task.setStatus(ReportExportStatus.PENDING);
        task.setRowCount(0);
        task.setCreatedAtMillis(createdAt);
        task.setUpdatedAtMillis(createdAt);
        task.setRecordedAt(new Date(createdAt));
        return task;
    }
}
