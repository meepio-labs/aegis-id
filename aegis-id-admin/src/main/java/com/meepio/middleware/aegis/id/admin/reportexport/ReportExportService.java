package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.admin.api.ReportExportRequest;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;

import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * 报表导出任务服务。
 *
 * <p>服务把“任务提交”和“任务执行”严格拆开：</p>
 * <ol>
 *   <li>提交前先生成 taskId 并持久化 PENDING；</li>
 *   <li>持久化成功后才投递给后台 Executor；</li>
 *   <li>执行线程用数据库 / 存储 CAS 推进 PENDING -> RUNNING -> SUCCESS；</li>
 *   <li>任何执行异常都会写入 FAILED，保留任务元数据和错误信息。</li>
 * </ol>
 *
 * <p>该顺序保证导出任务本身可审计、可恢复、不会因为响应丢失而消失。</p>
 */
public final class ReportExportService {

    /** 任务元数据与内容存储。 */
    private final ReportExportStore store;

    /** 生产观测报表服务；缺失时 OBSERVATION 任务会失败。 */
    private final ObservationReportService observationReportService;

    /** 业务抽样报告存储；缺失时业务报告导出任务会失败。 */
    private final BusinessIdSampleReportStore businessReportStore;

    /** 后台执行器。生产默认使用单线程，避免并发导出拖垮 DB。 */
    private final Executor executor;

    public ReportExportService(ReportExportStore store,
                               ObservationReportService observationReportService,
                               BusinessIdSampleReportStore businessReportStore,
                               Executor executor) {
        if (store == null) {
            throw new IllegalArgumentException("store must not be null");
        }
        if (executor == null) {
            throw new IllegalArgumentException("executor must not be null");
        }
        this.store = store;
        this.observationReportService = observationReportService;
        this.businessReportStore = businessReportStore;
        this.executor = executor;
    }

    /**
     * 提交导出任务。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验请求和认证主体，生成服务端 taskId；</li>
     *   <li>先把 PENDING 任务写入存储，任务意图在任何执行前可追溯；</li>
     *   <li>提交到 Executor；线程池拒绝时把任务推进 FAILED 并抛出异常；</li>
     *   <li>返回存储中的最新任务快照，调用方可立即展示任务状态。</li>
     * </ol>
     */
    public ReportExportTask submit(ReportExportRequest request,
                                   AdminPrincipal principal) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        request.validate();
        if (principal == null) {
            throw new IllegalArgumentException("principal must not be null");
        }
        final String taskId = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();

        ReportExportTask task = new ReportExportTask();
        task.setTaskId(taskId);
        task.setType(request.getType());
        task.setSceneId(request.normalizedSceneId());
        task.setTargetReportId(request.normalizedTargetReportId());
        task.setHistoryLimit(request.getHistoryLimit());
        task.setRequesterId(principal.getUserId());
        task.setRequesterSource(principal.getSourceType());
        task.setReason(request.getReason());
        task.setStatus(ReportExportStatus.PENDING);
        task.setRowCount(0);
        task.setCreatedAtMillis(now);
        task.setUpdatedAtMillis(now);
        task.setRecordedAt(new Date(now));

        store.create(task);
        try {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    execute(taskId);
                }
            });
        } catch (RejectedExecutionException ex) {
            boolean failed = store.fail(taskId,
                    "export executor rejected task: " + ex.getMessage(),
                    System.currentTimeMillis());
            if (!failed) {
                throw new AegisIdException(
                        "export task state changed while rejecting: " + taskId);
            }
            throw new AegisIdException(
                    "report export executor rejected task: " + taskId, ex);
        }
        ReportExportTask persisted = store.get(taskId);
        if (persisted == null) {
            throw new AegisIdException(
                    "export task disappeared after submit: " + taskId);
        }
        return persisted;
    }

    /**
     * 确定性执行一个任务。
     *
     * <p>该方法既供后台 Executor 调用，也供单元测试直接调用，避免测试依赖
     * 真实线程调度。执行流程：</p>
     * <ol>
     *   <li>读取任务并尝试 PENDING -> RUNNING CAS；</li>
     *   <li>生成对应类型 CSV；</li>
     *   <li>RUNNING -> SUCCESS 写入内容和行数；</li>
     *   <li>异常时 PENDING/RUNNING -> FAILED，并返回失败任务快照。</li>
     * </ol>
     */
    public ReportExportTask execute(String taskId) {
        ReportExportTask task = store.get(taskId);
        if (task == null) {
            throw new AegisIdException("export task not found: " + taskId);
        }
        if (!store.markRunning(taskId, System.currentTimeMillis())) {
            return store.get(taskId);
        }
        try {
            ReportExportCsvGenerator.ExportResult result =
                    ReportExportCsvGenerator.generate(task,
                            observationReportService, businessReportStore);
            if (!store.complete(taskId, result.getContent(),
                    result.getRowCount(), System.currentTimeMillis())) {
                throw new AegisIdException(
                        "export task state changed while completing: " + taskId);
            }
        } catch (RuntimeException ex) {
            if (!store.fail(taskId, safeMessage(ex),
                    System.currentTimeMillis())) {
                throw new AegisIdException(
                        "export task state changed while failing: " + taskId);
            }
        }
        ReportExportTask result = store.get(taskId);
        if (result == null) {
            throw new AegisIdException(
                    "export task disappeared after execution: " + taskId);
        }
        return result;
    }

    /** 查询任务元数据；不存在时返回 null。 */
    public ReportExportTask get(String taskId) {
        return store.get(taskId);
    }

    /** 查询最近任务元数据，不读取 CSV 内容。 */
    public List<ReportExportTask> list(int limit) {
        return store.list(limit);
    }

    /** 只读取 SUCCESS 任务内容。 */
    public String getContent(String taskId) {
        return store.getContent(taskId);
    }

    private static String safeMessage(RuntimeException ex) {
        String message = ex.getMessage();
        return message == null || message.trim().isEmpty()
                ? ex.getClass().getName() : message;
    }
}
