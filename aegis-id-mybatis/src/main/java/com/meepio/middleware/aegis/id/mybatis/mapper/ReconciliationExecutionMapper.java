package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.ReconciliationExecutionEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 对账执行摘要表的 MyBatis Mapper。
 *
 * <p>所有写操作必须由 {@code MyBatisReconciliationReportStore} 放在同一个
 * Spring 事务内执行，保证摘要与差异明细不会出现半写入状态。</p>
 */
public interface ReconciliationExecutionMapper {

    @Insert("INSERT INTO id_reconciliation_execution (report_id, scene_id, slot_id, "
            + "started_at, finished_at, duration_millis, execution_status, healthy, "
            + "critical, info_count, warn_count, critical_count, issue_count, "
            + "error_message) VALUES (#{reportId}, #{sceneId}, #{slotId}, "
            + "#{startedAt}, #{finishedAt}, #{durationMillis}, #{executionStatus}, "
            + "#{healthy}, #{critical}, #{infoCount}, #{warnCount}, #{criticalCount}, "
            + "#{issueCount}, #{errorMessage})")
    int insert(ReconciliationExecutionEntity execution);

    @Delete("DELETE FROM id_reconciliation_execution WHERE report_id = #{reportId}")
    int deleteByReportId(@Param("reportId") String reportId);

    @Select("SELECT report_id AS reportId, scene_id AS sceneId, slot_id AS slotId, "
            + "started_at AS startedAt, finished_at AS finishedAt, "
            + "duration_millis AS durationMillis, execution_status AS executionStatus, "
            + "healthy AS healthy, critical AS critical, info_count AS infoCount, "
            + "warn_count AS warnCount, critical_count AS criticalCount, "
            + "issue_count AS issueCount, error_message AS errorMessage "
            + "FROM id_reconciliation_execution WHERE report_id = #{reportId}")
    ReconciliationExecutionEntity selectByReportId(@Param("reportId") String reportId);

    /**
     * 管理后台分页查询执行摘要。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>按 sceneId / slotId / status 下推过滤；</li>
     *   <li>按开始时间和 reportId 倒序稳定排序；</li>
     *   <li>应用 LIMIT，不返回差异明细大字段。</li>
     * </ol>
     */
    @Select({"<script>",
            "SELECT report_id AS reportId, scene_id AS sceneId, slot_id AS slotId, ",
            "started_at AS startedAt, finished_at AS finishedAt, ",
            "duration_millis AS durationMillis, execution_status AS executionStatus, ",
            "healthy AS healthy, critical AS critical, info_count AS infoCount, ",
            "warn_count AS warnCount, critical_count AS criticalCount, ",
            "issue_count AS issueCount, error_message AS errorMessage ",
            "FROM id_reconciliation_execution ",
            "<where>",
            "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>",
            "<if test='slotId != null'>AND slot_id = #{slotId}</if>",
            "<if test='status != null'>AND execution_status = #{status}</if>",
            "</where>",
            "ORDER BY started_at DESC, report_id DESC LIMIT #{limit}",
            "</script>"})
    List<ReconciliationExecutionEntity> list(@Param("limit") int limit,
                                             @Param("sceneId") String sceneId,
                                             @Param("slotId") Integer slotId,
                                             @Param("status") String status);
}
