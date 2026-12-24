package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.junit.Test;

import java.util.Date;

import static org.junit.Assert.assertEquals;

/**
 * 报表导出留存清理测试。
 *
 * <p>清理线程是长期运行的兜底任务，必须做到两点：单次失败不中断调度；
 * 只删除终态任务，不碰 PENDING / RUNNING 的未决状态。</p>
 */
public class ReportExportRetentionJobTest {

    /** 验证 runOnce 会把保留期换算成 cutoff，并委托存储删除。 */
    @Test
    public void shouldDeleteTerminalTasksAfterRetention() {
        InMemoryReportExportStore store = new InMemoryReportExportStore(10);
        long now = System.currentTimeMillis();
        store.create(task("old", now - 91L * 24L * 60L * 60L * 1000L));
        store.markRunning("old", now);
        store.complete("old", "csv", 1, now);
        store.create(task("new", now));

        ReportExportRetentionJob job = new ReportExportRetentionJob(
                store, 90L * 24L * 60L * 60L * 1000L, 3600000L);

        assertEquals(1, job.runOnce());
        assertEquals(null, store.get("old"));
        assertEquals(ReportExportStatus.PENDING,
                store.get("new").getStatus());
    }

    /**
     * 验证周期入口捕获所有异常。
     *
     * <p>ScheduledExecutorService 的 fixed delay 任务一旦抛出异常，后续
     * 调度会被取消。因此 run 不能把存储异常继续抛给调度器。</p>
     */
    @Test
    public void shouldSwallowStoreFailureInScheduledRun() {
        ReportExportStore failingStore = new ReportExportStore() {
            @Override
            public void create(ReportExportTask task) {
                throw new UnsupportedOperationException();
            }

            @Override
            public ReportExportTask get(String taskId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean markRunning(String taskId,
                    long updatedAtMillis) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean complete(String taskId, String content,
                    int rowCount, long updatedAtMillis) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean fail(String taskId, String errorMessage,
                    long updatedAtMillis) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.List<ReportExportTask> list(int limit) {
                throw new UnsupportedOperationException();
            }

            @Override
            public String getContent(String taskId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int deleteTerminalOlderThan(long cutoffMillis) {
                throw new AegisIdException("cleanup failed");
            }
        };
        ReportExportRetentionJob job = new ReportExportRetentionJob(
                failingStore, 1000L, 1000L);

        job.run();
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
