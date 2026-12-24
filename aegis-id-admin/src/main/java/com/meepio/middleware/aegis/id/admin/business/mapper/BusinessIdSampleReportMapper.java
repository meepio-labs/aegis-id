package com.meepio.middleware.aegis.id.admin.business.mapper;

import com.meepio.middleware.aegis.id.admin.business.entity.BusinessIdSampleReportEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 业务 ID 抽样对账摘要表的 MyBatis Mapper。
 *
 * <p>所有写操作必须由 {@code MyBatisBusinessIdSampleReportStore} 包裹在
 * 同一 Spring 事务内执行，保证摘要与差异明细不会出现半写入状态。</p>
 */
public interface BusinessIdSampleReportMapper {

    /** 插入报告摘要。 */
    @Insert("INSERT INTO id_business_reconciliation_report ("
            + "report_id, scene_id, scene_mode, source_name, sample_count, "
            + "checked_at, healthy, critical, info_count, warn_count, "
            + "critical_count, issue_count, recorded_at) VALUES ("
            + "#{reportId}, #{sceneId}, #{sceneMode}, #{sourceName}, "
            + "#{sampleCount}, #{checkedAt}, #{healthy}, #{critical}, "
            + "#{infoCount}, #{warnCount}, #{criticalCount}, #{issueCount}, "
            + "#{recordedAt})")
    int insert(BusinessIdSampleReportEntity report);

    /** 删除同 reportId 的旧摘要，保持覆盖语义。 */
    @Delete("DELETE FROM id_business_reconciliation_report "
            + "WHERE report_id = #{reportId}")
    int deleteByReportId(@Param("reportId") String reportId);

    /** 按报告 ID 查询摘要。 */
    @Select("SELECT report_id AS reportId, scene_id AS sceneId, "
            + "scene_mode AS sceneMode, source_name AS sourceName, "
            + "sample_count AS sampleCount, checked_at AS checkedAt, "
            + "healthy AS healthy, critical AS critical, "
            + "info_count AS infoCount, warn_count AS warnCount, "
            + "critical_count AS criticalCount, issue_count AS issueCount, "
            + "recorded_at AS recordedAt "
            + "FROM id_business_reconciliation_report "
            + "WHERE report_id = #{reportId}")
    BusinessIdSampleReportEntity selectByReportId(
            @Param("reportId") String reportId);

    /**
     * 分页查询最近报告摘要。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>按 sceneId 下推过滤；</li>
     *   <li>按 checkedAt 和 reportId 倒序稳定排序；</li>
     *   <li>应用 LIMIT，不返回差异明细。</li>
     * </ol>
     */
    @Select("<script>"
            + "SELECT report_id AS reportId, scene_id AS sceneId, "
            + "scene_mode AS sceneMode, source_name AS sourceName, "
            + "sample_count AS sampleCount, checked_at AS checkedAt, "
            + "healthy AS healthy, critical AS critical, "
            + "info_count AS infoCount, warn_count AS warnCount, "
            + "critical_count AS criticalCount, issue_count AS issueCount, "
            + "recorded_at AS recordedAt "
            + "FROM id_business_reconciliation_report "
            + "<where>"
            + "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>"
            + "</where>"
            + "ORDER BY checked_at DESC, report_id DESC LIMIT #{limit}"
            + "</script>")
    List<BusinessIdSampleReportEntity> list(@Param("limit") int limit,
                                             @Param("sceneId") String sceneId);
}
