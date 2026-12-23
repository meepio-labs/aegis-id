package com.meepio.middleware.aegis.id.admin.approval.mapper;

import com.meepio.middleware.aegis.id.admin.approval.AdminApprovalQuery;
import com.meepio.middleware.aegis.id.admin.approval.entity.AdminApprovalRecordEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 管理审批表的 MyBatis Mapper。
 *
 * <p>SQL 全部显式写在注解中，避免依赖 XML 资源扫描；所有状态推进都带
 * expected status 条件，让数据库行锁保证审批单只能被消费一次。</p>
 */
public interface AdminApprovalRecordMapper {

    /** 插入新的 PENDING 审批单；approvalId 冲突时由唯一键拒绝。 */
    @Insert("INSERT INTO id_admin_approval_record ("
            + "approval_id, operation_type, scene_id, slot_id, requester_id, "
            + "requester_source, reason, target_snapshot, status, approver_id, "
            + "approver_source, decision_reason, created_at_millis, "
            + "decided_at_millis, consumed_at_millis, recorded_at) VALUES ("
            + "#{approvalId}, #{operationType}, #{sceneId}, #{slotId}, "
            + "#{requesterId}, #{requesterSource}, #{reason}, #{targetSnapshot}, "
            + "#{status}, #{approverId}, #{approverSource}, #{decisionReason}, "
            + "#{createdAtMillis}, #{decidedAtMillis}, #{consumedAtMillis}, "
            + "#{recordedAt})")
    int insert(AdminApprovalRecordEntity entity);

    /** 按主键查询。 */
    @Select("SELECT approval_id AS approvalId, operation_type AS operationType, "
            + "scene_id AS sceneId, slot_id AS slotId, requester_id AS requesterId, "
            + "requester_source AS requesterSource, reason AS reason, "
            + "target_snapshot AS targetSnapshot, status AS status, "
            + "approver_id AS approverId, approver_source AS approverSource, "
            + "decision_reason AS decisionReason, "
            + "created_at_millis AS createdAtMillis, "
            + "decided_at_millis AS decidedAtMillis, "
            + "consumed_at_millis AS consumedAtMillis, recorded_at AS recordedAt "
            + "FROM id_admin_approval_record WHERE approval_id = #{approvalId}")
    AdminApprovalRecordEntity selectByApprovalId(@Param("approvalId") String approvalId);

    /**
     * 条件写决策结果。
     *
     * <p>执行流程：先比较 expectedStatus，再写入决策字段与 targetStatus。
     * 影响行数为 0 表示审批单已被并发处理，调用方必须返回冲突。</p>
     */
    @Update("UPDATE id_admin_approval_record SET "
            + "status = #{target.status}, approver_id = #{target.approverId}, "
            + "approver_source = #{target.approverSource}, "
            + "decision_reason = #{target.decisionReason}, "
            + "decided_at_millis = #{target.decidedAtMillis} "
            + "WHERE approval_id = #{approvalId} AND status = #{expectedStatus}")
    int decide(@Param("approvalId") String approvalId,
               @Param("expectedStatus") String expectedStatus,
               @Param("target") AdminApprovalRecordEntity target);

    /**
     * 条件消费 APPROVED 审批单。
     *
     * <p>该语句是一次性消费的核心防线：两个并发高危请求只有一个能把
     * 状态从 APPROVED 改成 CONSUMED，另一个会看到影响行数为 0。</p>
     */
    @Update("UPDATE id_admin_approval_record SET "
            + "status = 'CONSUMED', consumed_at_millis = #{consumedAtMillis} "
            + "WHERE approval_id = #{approvalId} AND status = #{expectedStatus}")
    int consume(@Param("approvalId") String approvalId,
                @Param("expectedStatus") String expectedStatus,
                @Param("consumedAtMillis") long consumedAtMillis);

    /**
     * 条件查询列表。
     *
     * <p>使用 &lt;script&gt; 动态拼接可选过滤条件；limit 已在控制层校验，
     * 不直接来自未约束的请求字符串。</p>
     */
    @Select("<script>"
            + "SELECT approval_id AS approvalId, operation_type AS operationType, "
            + "scene_id AS sceneId, slot_id AS slotId, requester_id AS requesterId, "
            + "requester_source AS requesterSource, reason AS reason, "
            + "target_snapshot AS targetSnapshot, status AS status, "
            + "approver_id AS approverId, approver_source AS approverSource, "
            + "decision_reason AS decisionReason, "
            + "created_at_millis AS createdAtMillis, "
            + "decided_at_millis AS decidedAtMillis, "
            + "consumed_at_millis AS consumedAtMillis, recorded_at AS recordedAt "
            + "FROM id_admin_approval_record "
            + "<where>"
            + "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>"
            + "<if test='slotId != null'>AND slot_id = #{slotId}</if>"
            + "<if test='operationType != null'>AND operation_type = #{operationType}</if>"
            + "<if test='status != null'>AND status = #{status}</if>"
            + "<if test='requesterId != null'>AND requester_id = #{requesterId}</if>"
            + "</where>"
            + "ORDER BY created_at_millis DESC, approval_id DESC LIMIT #{limit}"
            + "</script>")
    List<AdminApprovalRecordEntity> list(AdminApprovalQuery query);
}
