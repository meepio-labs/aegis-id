package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.admin.reportexport.entity.ReportExportTaskEntity;
import com.meepio.middleware.aegis.id.admin.reportexport.mapper.ReportExportTaskMapper;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 基于 MyBatis 的报表导出任务存储。
 *
 * <p>该实现把任务状态机和 CSV 内容持久化到 {@code id_report_export_task}。
 * 服务重启后仍能查询任务历史并下载成功内容；超过留存期的终态任务由
 * {@link ReportExportRetentionJob} 删除。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * 1. create：先插入 PENDING，保证导出意图在执行前可追溯
 * 2. markRunning：数据库按 PENDING 条件 CAS，防止重复执行
 * 3. complete：同一行内保存 SUCCESS、行数和 CSV 内容
 * 4. fail：保留失败原因，清空半成品内容
 * 5. list：排除 content 字段，避免列表查询拖入大 CSV
 * </pre>
 */
public final class MyBatisReportExportStore implements ReportExportStore {

    /** MyBatis 会话模板。 */
    private final SqlSessionTemplate sqlSessionTemplate;

    public MyBatisReportExportStore(SqlSessionTemplate sqlSessionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new AegisIdException("sqlSessionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        registerMappers(sqlSessionTemplate.getConfiguration());
    }

    /**
     * 幂等注册 Mapper。
     *
     * <p>不要求宿主开启 @MapperScan。与审计、事件等管理后台存储保持一致，
     * 避免不同应用的 MyBatis 配置差异导致导出能力时有时无。</p>
     */
    private static void registerMappers(Configuration configuration) {
        if (!configuration.hasMapper(ReportExportTaskMapper.class)) {
            configuration.addMapper(ReportExportTaskMapper.class);
        }
    }

    /** 插入 PENDING 任务；taskId 冲突时由数据库唯一键拒绝。 */
    @Override
    public void create(ReportExportTask task) {
        if (task == null || isBlank(task.getTaskId())) {
            throw new AegisIdException("export task must have taskId");
        }
        if (task.getStatus() != ReportExportStatus.PENDING) {
            throw new AegisIdException("new export task must be PENDING");
        }
        int inserted = mapper().insert(toEntity(task));
        if (inserted != 1) {
            throw new AegisIdException(
                    "failed to persist export task: " + task.getTaskId());
        }
    }

    /** 查询任务元数据；不存在时返回 null。 */
    @Override
    public ReportExportTask get(String taskId) {
        if (isBlank(taskId)) {
            return null;
        }
        ReportExportTaskEntity entity = mapper().selectByTaskId(taskId);
        return entity == null ? null : toTask(entity);
    }

    /** 数据库 CAS：PENDING -> RUNNING。 */
    @Override
    public boolean markRunning(String taskId, long updatedAtMillis) {
        if (isBlank(taskId)) {
            return false;
        }
        return mapper().markRunning(taskId, updatedAtMillis) == 1;
    }

    /** 数据库 CAS：RUNNING -> SUCCESS，并保存内容。 */
    @Override
    public boolean complete(String taskId, String content, int rowCount,
                            long updatedAtMillis) {
        if (isBlank(taskId) || content == null) {
            return false;
        }
        return mapper().complete(taskId, content, rowCount,
                updatedAtMillis) == 1;
    }

    /** 数据库 CAS：PENDING / RUNNING -> FAILED。 */
    @Override
    public boolean fail(String taskId, String errorMessage,
                        long updatedAtMillis) {
        if (isBlank(taskId)) {
            return false;
        }
        return mapper().fail(taskId, errorMessage, updatedAtMillis) == 1;
    }

    /** 查询最近任务，不读取 content。 */
    @Override
    public List<ReportExportTask> list(int limit) {
        if (limit <= 0) {
            throw new AegisIdException("limit must be positive");
        }
        List<ReportExportTaskEntity> entities = mapper().list(limit);
        List<ReportExportTask> result =
                new ArrayList<ReportExportTask>(entities.size());
        for (ReportExportTaskEntity entity : entities) {
            result.add(toTask(entity));
        }
        return result;
    }

    /** 仅读取 SUCCESS 内容。 */
    @Override
    public String getContent(String taskId) {
        if (isBlank(taskId)) {
            return null;
        }
        return mapper().selectContent(taskId);
    }

    /** 删除超过留存期的终态任务。 */
    @Override
    public int deleteTerminalOlderThan(long cutoffMillis) {
        return mapper().deleteTerminalOlderThan(cutoffMillis);
    }

    private ReportExportTaskMapper mapper() {
        return sqlSessionTemplate.getMapper(ReportExportTaskMapper.class);
    }

    private static ReportExportTaskEntity toEntity(ReportExportTask task) {
        ReportExportTaskEntity entity = new ReportExportTaskEntity();
        entity.setTaskId(task.getTaskId());
        entity.setType(task.getType().name());
        entity.setSceneId(task.getSceneId());
        entity.setTargetReportId(task.getTargetReportId());
        entity.setHistoryLimit(task.getHistoryLimit());
        entity.setRequesterId(task.getRequesterId());
        entity.setRequesterSource(task.getRequesterSource());
        entity.setReason(task.getReason());
        entity.setStatus(task.getStatus().name());
        entity.setRowCount(task.getRowCount());
        entity.setErrorMessage(task.getErrorMessage());
        entity.setCreatedAtMillis(task.getCreatedAtMillis());
        entity.setUpdatedAtMillis(task.getUpdatedAtMillis());
        Date recordedAt = task.getRecordedAt();
        entity.setRecordedAt(recordedAt == null ? new Date()
                : new Date(recordedAt.getTime()));
        entity.setContent(null);
        return entity;
    }

    private static ReportExportTask toTask(ReportExportTaskEntity entity) {
        ReportExportTask task = new ReportExportTask();
        task.setTaskId(entity.getTaskId());
        task.setType(ReportExportType.valueOf(entity.getType()));
        task.setSceneId(entity.getSceneId());
        task.setTargetReportId(entity.getTargetReportId());
        task.setHistoryLimit(entity.getHistoryLimit());
        task.setRequesterId(entity.getRequesterId());
        task.setRequesterSource(entity.getRequesterSource());
        task.setReason(entity.getReason());
        task.setStatus(ReportExportStatus.valueOf(entity.getStatus()));
        task.setRowCount(entity.getRowCount());
        task.setErrorMessage(entity.getErrorMessage());
        task.setCreatedAtMillis(entity.getCreatedAtMillis());
        task.setUpdatedAtMillis(entity.getUpdatedAtMillis());
        Date recordedAt = entity.getRecordedAt();
        task.setRecordedAt(recordedAt == null ? null
                : new Date(recordedAt.getTime()));
        return task;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
