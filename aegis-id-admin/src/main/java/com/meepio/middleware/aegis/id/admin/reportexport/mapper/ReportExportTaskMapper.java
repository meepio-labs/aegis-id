package com.meepio.middleware.aegis.id.admin.reportexport.mapper;

import com.meepio.middleware.aegis.id.admin.reportexport.entity.ReportExportTaskEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 报表导出任务表的 MyBatis Mapper。
 *
 * <p>所有状态推进 SQL 都带状态条件，形成数据库层 CAS。并发线程同时执行
 * 同一个 taskId 时，只有一个线程能把 PENDING 改为 RUNNING。</p>
 */
public interface ReportExportTaskMapper {

    /** 插入 PENDING 任务。 */
    @Insert("INSERT INTO id_report_export_task (task_id, type, scene_id, "
            + "target_report_id, history_limit, requester_id, "
            + "requester_source, reason, status, row_count, error_message, "
            + "created_at_millis, updated_at_millis, recorded_at, content) "
            + "VALUES (#{taskId}, #{type}, #{sceneId}, #{targetReportId}, "
            + "#{historyLimit}, #{requesterId}, #{requesterSource}, "
            + "#{reason}, #{status}, 0, NULL, #{createdAtMillis}, "
            + "#{updatedAtMillis}, #{recordedAt}, NULL)")
    int insert(ReportExportTaskEntity task);

    /** 查询任务元数据，不读取 content 大字段。 */
    @Select("SELECT task_id AS taskId, type AS type, scene_id AS sceneId, "
            + "target_report_id AS targetReportId, "
            + "history_limit AS historyLimit, requester_id AS requesterId, "
            + "requester_source AS requesterSource, reason AS reason, "
            + "status AS status, row_count AS rowCount, "
            + "error_message AS errorMessage, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, "
            + "recorded_at AS recordedAt "
            + "FROM id_report_export_task WHERE task_id = #{taskId}")
    ReportExportTaskEntity selectByTaskId(@Param("taskId") String taskId);

    /** 按创建时间倒序查询任务元数据，不读取 content 大字段。 */
    @Select("SELECT task_id AS taskId, type AS type, scene_id AS sceneId, "
            + "target_report_id AS targetReportId, "
            + "history_limit AS historyLimit, requester_id AS requesterId, "
            + "requester_source AS requesterSource, reason AS reason, "
            + "status AS status, row_count AS rowCount, "
            + "error_message AS errorMessage, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, "
            + "recorded_at AS recordedAt "
            + "FROM id_report_export_task "
            + "ORDER BY created_at_millis DESC, task_id DESC LIMIT #{limit}")
    List<ReportExportTaskEntity> list(@Param("limit") int limit);

    /** PENDING -> RUNNING 的数据库 CAS。 */
    @Update("UPDATE id_report_export_task SET status = 'RUNNING', "
            + "updated_at_millis = #{updatedAtMillis} "
            + "WHERE task_id = #{taskId} AND status = 'PENDING'")
    int markRunning(@Param("taskId") String taskId,
                    @Param("updatedAtMillis") long updatedAtMillis);

    /** RUNNING -> SUCCESS，并写入 CSV 内容和行数。 */
    @Update("UPDATE id_report_export_task SET status = 'SUCCESS', "
            + "row_count = #{rowCount}, error_message = NULL, "
            + "updated_at_millis = #{updatedAtMillis}, content = #{content} "
            + "WHERE task_id = #{taskId} AND status = 'RUNNING'")
    int complete(@Param("taskId") String taskId,
                 @Param("content") String content,
                 @Param("rowCount") int rowCount,
                 @Param("updatedAtMillis") long updatedAtMillis);

    /** PENDING / RUNNING -> FAILED，SUCCESS 不可覆盖。 */
    @Update("UPDATE id_report_export_task SET status = 'FAILED', "
            + "error_message = #{errorMessage}, content = NULL, "
            + "updated_at_millis = #{updatedAtMillis} "
            + "WHERE task_id = #{taskId} "
            + "AND status IN ('PENDING', 'RUNNING')")
    int fail(@Param("taskId") String taskId,
             @Param("errorMessage") String errorMessage,
             @Param("updatedAtMillis") long updatedAtMillis);

    /** 仅读取 SUCCESS 任务内容；非成功状态返回 NULL。 */
    @Select("SELECT content FROM id_report_export_task "
            + "WHERE task_id = #{taskId} AND status = 'SUCCESS'")
    String selectContent(@Param("taskId") String taskId);

    /** 删除早于 cutoff 的终态任务和内容。 */
    @Delete("DELETE FROM id_report_export_task "
            + "WHERE created_at_millis < #{cutoffMillis} "
            + "AND status IN ('SUCCESS', 'FAILED')")
    int deleteTerminalOlderThan(@Param("cutoffMillis") long cutoffMillis);
}
