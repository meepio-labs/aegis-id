package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.core.AegisIdException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 内存版报表导出任务存储。
 *
 * <p>该实现用于本地演示、最小控制面和单元测试。任务元数据与内容都只
 * 保存在进程内，服务重启即丢失；生产环境必须使用
 * {@link MyBatisReportExportStore} 或宿主提供的持久化实现。</p>
 *
 * <p>容量满时创建任务会显式失败，而不是淘汰历史任务。原因是导出任务
 * 是审计证据：静默删除可能让“谁导出过报表”在复盘时无法解释。</p>
 */
public final class InMemoryReportExportStore implements ReportExportStore {

    /** 最大任务容量；由构造参数传入，必须为正数。 */
    private final int capacity;

    /** taskId -> 任务元数据。所有读写都使用 storeLock 串行化。 */
    private final Map<String, ReportExportTask> tasks =
            new HashMap<String, ReportExportTask>();

    /** taskId -> 已成功生成的 CSV 内容。 */
    private final Map<String, String> contents =
            new HashMap<String, String>();

    /** 保护任务与内容的单一监视锁，保证 CAS 语义简单可验证。 */
    private final Object storeLock = new Object();

    public InMemoryReportExportStore(int capacity) {
        if (capacity <= 0) {
            throw new AegisIdException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    /**
     * 创建任务。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验 taskId 与 PENDING 状态，避免存储被错误用于终态恢复；</li>
     *   <li>容量已满时拒绝创建，保留全部既有审计证据；</li>
     *   <li>深拷贝领域对象，防止调用方后续修改破坏存储内状态。</li>
     * </ol>
     */
    @Override
    public void create(ReportExportTask task) {
        if (task == null || isBlank(task.getTaskId())) {
            throw new AegisIdException("export task must have taskId");
        }
        if (task.getStatus() != ReportExportStatus.PENDING) {
            throw new AegisIdException("new export task must be PENDING");
        }
        synchronized (storeLock) {
            if (tasks.containsKey(task.getTaskId())) {
                throw new AegisIdException(
                        "export task already exists: " + task.getTaskId());
            }
            if (tasks.size() >= capacity) {
                throw new AegisIdException(
                        "report export store is full; increase capacity or "
                                + "configure persistent store");
            }
            tasks.put(task.getTaskId(), copy(task));
        }
    }

    /** 读取任务副本；不存在时返回 null。 */
    @Override
    public ReportExportTask get(String taskId) {
        if (isBlank(taskId)) {
            return null;
        }
        synchronized (storeLock) {
            ReportExportTask task = tasks.get(taskId);
            return task == null ? null : copy(task);
        }
    }

    /**
     * PENDING -> RUNNING。
     *
     * <p>只有当前状态精确匹配时才推进，防止两个线程同时执行同一个任务，
     * 或一个已 FAILED 的任务被重新拉起。</p>
     */
    @Override
    public boolean markRunning(String taskId, long updatedAtMillis) {
        synchronized (storeLock) {
            ReportExportTask task = tasks.get(taskId);
            if (task == null
                    || task.getStatus() != ReportExportStatus.PENDING) {
                return false;
            }
            task.setStatus(ReportExportStatus.RUNNING);
            task.setUpdatedAtMillis(updatedAtMillis);
            return true;
        }
    }

    /**
     * RUNNING -> SUCCESS。
     *
     * <p>内容和任务元数据在同一个锁内更新，内存实现中不会出现任务为
     * SUCCESS 但内容不可下载的窗口。</p>
     */
    @Override
    public boolean complete(String taskId, String content, int rowCount,
                            long updatedAtMillis) {
        if (content == null) {
            throw new AegisIdException("export content must not be null");
        }
        synchronized (storeLock) {
            ReportExportTask task = tasks.get(taskId);
            if (task == null
                    || task.getStatus() != ReportExportStatus.RUNNING) {
                return false;
            }
            task.setStatus(ReportExportStatus.SUCCESS);
            task.setRowCount(rowCount);
            task.setErrorMessage(null);
            task.setUpdatedAtMillis(updatedAtMillis);
            contents.put(taskId, content);
            return true;
        }
    }

    /**
     * PENDING / RUNNING -> FAILED。
     *
     * <p>成功终态不可覆盖。失败任务保留元数据和错误信息，内容保持缺失，
     * 让调用方能明确区分“导出失败”和“导出成功但内容被清理”。</p>
     */
    @Override
    public boolean fail(String taskId, String errorMessage,
                        long updatedAtMillis) {
        synchronized (storeLock) {
            ReportExportTask task = tasks.get(taskId);
            if (task == null || isTerminal(task.getStatus())) {
                return false;
            }
            task.setStatus(ReportExportStatus.FAILED);
            task.setErrorMessage(errorMessage);
            task.setUpdatedAtMillis(updatedAtMillis);
            contents.remove(taskId);
            return true;
        }
    }

    /** 按创建时间倒序返回副本，最多 limit 条。 */
    @Override
    public List<ReportExportTask> list(int limit) {
        if (limit <= 0) {
            throw new AegisIdException("limit must be positive");
        }
        synchronized (storeLock) {
            List<ReportExportTask> result =
                    new ArrayList<ReportExportTask>(tasks.values());
            Collections.sort(result,
                    new Comparator<ReportExportTask>() {
                        @Override
                        public int compare(ReportExportTask left,
                                           ReportExportTask right) {
                            int byTime = Long.compare(
                                    right.getCreatedAtMillis(),
                                    left.getCreatedAtMillis());
                            return byTime != 0 ? byTime
                                    : right.getTaskId().compareTo(
                                            left.getTaskId());
                        }
                    });
            int size = Math.min(limit, result.size());
            List<ReportExportTask> page =
                    new ArrayList<ReportExportTask>(size);
            for (int i = 0; i < size; i++) {
                page.add(copy(result.get(i)));
            }
            return page;
        }
    }

    /** 只返回 SUCCESS 任务内容，防止下载失败任务时得到半成品 CSV。 */
    @Override
    public String getContent(String taskId) {
        if (isBlank(taskId)) {
            return null;
        }
        synchronized (storeLock) {
            ReportExportTask task = tasks.get(taskId);
            if (task == null || task.getStatus() != ReportExportStatus.SUCCESS) {
                return null;
            }
            return contents.get(taskId);
        }
    }

    /**
     * 删除早于 cutoff 的终态任务。
     *
     * <p>执行流程：先删除内容，再删除元数据；由于整个过程持有同一把锁，
     * 不会出现列表中仍显示 SUCCESS 但内容已被清理的可见窗口。</p>
     */
    @Override
    public int deleteTerminalOlderThan(long cutoffMillis) {
        synchronized (storeLock) {
            int deleted = 0;
            Iterator<Map.Entry<String, ReportExportTask>> iterator =
                    tasks.entrySet().iterator();
            while (iterator.hasNext()) {
                ReportExportTask task = iterator.next().getValue();
                if (isTerminal(task.getStatus())
                        && task.getCreatedAtMillis() < cutoffMillis) {
                    contents.remove(task.getTaskId());
                    iterator.remove();
                    deleted++;
                }
            }
            return deleted;
        }
    }

    private static boolean isTerminal(ReportExportStatus status) {
        return status == ReportExportStatus.SUCCESS
                || status == ReportExportStatus.FAILED;
    }

    private static ReportExportTask copy(ReportExportTask source) {
        ReportExportTask target = new ReportExportTask();
        target.setTaskId(source.getTaskId());
        target.setType(source.getType());
        target.setSceneId(source.getSceneId());
        target.setTargetReportId(source.getTargetReportId());
        target.setHistoryLimit(source.getHistoryLimit());
        target.setRequesterId(source.getRequesterId());
        target.setRequesterSource(source.getRequesterSource());
        target.setReason(source.getReason());
        target.setStatus(source.getStatus());
        target.setRowCount(source.getRowCount());
        target.setErrorMessage(source.getErrorMessage());
        target.setCreatedAtMillis(source.getCreatedAtMillis());
        target.setUpdatedAtMillis(source.getUpdatedAtMillis());
        Date recordedAt = source.getRecordedAt();
        target.setRecordedAt(recordedAt == null ? null
                : new Date(recordedAt.getTime()));
        return target;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
