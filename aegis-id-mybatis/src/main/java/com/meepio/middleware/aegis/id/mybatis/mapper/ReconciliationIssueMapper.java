package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.ReconciliationIssueEntity;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 对账差异明细表的 MyBatis Mapper。
 *
 * <p>明细行必须与执行摘要同事务写入。查询时按 issueSeq 升序恢复
 * 原始差异顺序，便于值班按报告逐条定位。</p>
 */
public interface ReconciliationIssueMapper {

    @Insert("INSERT INTO id_reconciliation_issue (report_id, issue_seq, code, "
            + "severity, message, expected, observed) VALUES (#{reportId}, "
            + "#{issueSeq}, #{code}, #{severity}, #{message}, #{expected}, #{observed})")
    int insert(ReconciliationIssueEntity issue);

    @Delete("DELETE FROM id_reconciliation_issue WHERE report_id = #{reportId}")
    int deleteByReportId(@Param("reportId") String reportId);

    @Select("SELECT report_id AS reportId, issue_seq AS issueSeq, code AS code, "
            + "severity AS severity, message AS message, expected AS expected, "
            + "observed AS observed FROM id_reconciliation_issue "
            + "WHERE report_id = #{reportId} ORDER BY issue_seq ASC")
    List<ReconciliationIssueEntity> listByReportId(@Param("reportId") String reportId);
}
