package com.meepio.middleware.aegis.id.admin.business.mapper;

import com.meepio.middleware.aegis.id.admin.business.entity.BusinessIdSampleIssueEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 业务 ID 抽样对账差异明细表的 MyBatis Mapper。
 *
 * <p>写操作必须与报告摘要处于同一事务。查询时按 issueSeq 升序返回，
 * 保持报告生成时的差异顺序。</p>
 */
public interface BusinessIdSampleIssueMapper {

    /** 插入一条差异明细。 */
    @Insert("INSERT INTO id_business_reconciliation_issue ("
            + "report_id, issue_seq, code, severity, message, expected, "
            + "observed) VALUES (#{reportId}, #{issueSeq}, #{code}, "
            + "#{severity}, #{message}, #{expected}, #{observed})")
    int insert(BusinessIdSampleIssueEntity issue);

    /** 删除同一报告下的全部差异，避免重复写入造成追加。 */
    @Delete("DELETE FROM id_business_reconciliation_issue "
            + "WHERE report_id = #{reportId}")
    int deleteByReportId(@Param("reportId") String reportId);

    /** 按报告 ID 查询差异明细，按 issueSeq 升序返回。 */
    @Select("SELECT report_id AS reportId, issue_seq AS issueSeq, "
            + "code AS code, severity AS severity, message AS message, "
            + "expected AS expected, observed AS observed "
            + "FROM id_business_reconciliation_issue "
            + "WHERE report_id = #{reportId} ORDER BY issue_seq ASC")
    List<BusinessIdSampleIssueEntity> listByReportId(
            @Param("reportId") String reportId);
}
