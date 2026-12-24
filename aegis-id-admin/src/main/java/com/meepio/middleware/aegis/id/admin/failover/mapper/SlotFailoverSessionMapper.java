package com.meepio.middleware.aegis.id.admin.failover.mapper;

import com.meepio.middleware.aegis.id.admin.failover.entity.SlotFailoverSessionEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 槽故障切换会话表的 MyBatis Mapper。
 *
 * <p>所有状态推进都带 expectedStatus。两个管理服务实例并发操作同一会话
 * 时，只有一个 UPDATE 会影响 1 行；另一个必须返回冲突并重新读取。</p>
 */
public interface SlotFailoverSessionMapper {

    /** 插入完整会话快照；sessionId 唯一键冲突由上层转换为 false。 */
    @Insert("INSERT INTO id_slot_failover_session ("
            + "session_id, scene_id, slot_id, expected_epoch, status, "
            + "db_authorized_end, isolation_evidence, isolated_frontier, "
            + "operator_safe_end, safe_authorized_end, promoted_epoch, "
            + "operator, reason, error_message, created_at_millis, "
            + "updated_at_millis, recorded_at) VALUES ("
            + "#{sessionId}, #{sceneId}, #{slotId}, #{expectedEpoch}, "
            + "#{status}, #{dbAuthorizedEnd}, #{isolationEvidence}, "
            + "#{isolatedFrontier}, #{operatorSafeEnd}, #{safeAuthorizedEnd}, "
            + "#{promotedEpoch}, #{operator}, #{reason}, #{errorMessage}, "
            + "#{createdAtMillis}, #{updatedAtMillis}, #{recordedAt})")
    int insert(SlotFailoverSessionEntity entity);

    /** 按会话 ID 查询完整快照。 */
    @Select("SELECT session_id AS sessionId, scene_id AS sceneId, "
            + "slot_id AS slotId, expected_epoch AS expectedEpoch, "
            + "status AS status, db_authorized_end AS dbAuthorizedEnd, "
            + "isolation_evidence AS isolationEvidence, "
            + "isolated_frontier AS isolatedFrontier, "
            + "operator_safe_end AS operatorSafeEnd, "
            + "safe_authorized_end AS safeAuthorizedEnd, "
            + "promoted_epoch AS promotedEpoch, operator AS operator, "
            + "reason AS reason, error_message AS errorMessage, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, recorded_at AS recordedAt "
            + "FROM id_slot_failover_session WHERE session_id = #{sessionId}")
    SlotFailoverSessionEntity selectBySessionId(
            @Param("sessionId") String sessionId);

    /**
     * 条件推进会话状态。
     *
     * <p>WHERE 中的 expectedStatus 是并发防线；target 的所有证据字段会
     * 一起覆盖，覆盖前必须已经由服务层保证来源于当前状态。</p>
     */
    @Update("UPDATE id_slot_failover_session SET "
            + "status = #{target.status}, "
            + "isolation_evidence = #{target.isolationEvidence}, "
            + "isolated_frontier = #{target.isolatedFrontier}, "
            + "operator_safe_end = #{target.operatorSafeEnd}, "
            + "safe_authorized_end = #{target.safeAuthorizedEnd}, "
            + "promoted_epoch = #{target.promotedEpoch}, "
            + "error_message = #{target.errorMessage}, "
            + "updated_at_millis = #{target.updatedAtMillis} "
            + "WHERE session_id = #{sessionId} "
            + "AND status = #{expectedStatus}")
    int update(@Param("sessionId") String sessionId,
               @Param("expectedStatus") String expectedStatus,
               @Param("target") SlotFailoverSessionEntity target);

    /** 条件查询列表，按创建时间倒序返回。 */
    @Select("<script>"
            + "SELECT session_id AS sessionId, scene_id AS sceneId, "
            + "slot_id AS slotId, expected_epoch AS expectedEpoch, "
            + "status AS status, db_authorized_end AS dbAuthorizedEnd, "
            + "isolation_evidence AS isolationEvidence, "
            + "isolated_frontier AS isolatedFrontier, "
            + "operator_safe_end AS operatorSafeEnd, "
            + "safe_authorized_end AS safeAuthorizedEnd, "
            + "promoted_epoch AS promotedEpoch, operator AS operator, "
            + "reason AS reason, error_message AS errorMessage, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, recorded_at AS recordedAt "
            + "FROM id_slot_failover_session "
            + "<where>"
            + "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>"
            + "<if test='slotId != null'>AND slot_id = #{slotId}</if>"
            + "<if test='status != null'>AND status = #{status}</if>"
            + "</where>"
            + "ORDER BY created_at_millis DESC, session_id DESC LIMIT #{limit}"
            + "</script>")
    List<SlotFailoverSessionEntity> list(SlotFailoverSessionQuery query);
}
