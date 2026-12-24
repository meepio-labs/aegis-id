package com.meepio.middleware.aegis.id.admin.recovery.mapper;

import com.meepio.middleware.aegis.id.admin.recovery.entity.SlotRecoverySessionEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 槽恢复会话表 MyBatis Mapper。
 *
 * <p>所有状态推进都带 expectedStatus。UPDATE 同时重算 active_scope：终态
 * 写 null 释放同槽占位，非终态继续持有 {@code sceneId:slotId}。并发管理
 * 实例推进同一会话时，只有一个 SQL 影响 1 行。</p>
 */
public interface SlotRecoverySessionMapper {

    /** 插入完整恢复会话；唯一键冲突由上层转换为 false。 */
    @Insert("INSERT INTO id_slot_recovery_session ("
            + "session_id, scene_id, slot_id, expected_epoch, "
            + "expected_route_version, status, db_authorized_end, "
            + "new_redis_bucket, redis_ready_evidence, "
            + "old_entry_isolation_evidence, recovered_route_version, "
            + "operator, reason, error_message, created_at_millis, "
            + "updated_at_millis, active_scope, recorded_at) VALUES ("
            + "#{sessionId}, #{sceneId}, #{slotId}, #{expectedEpoch}, "
            + "#{expectedRouteVersion}, #{status}, #{dbAuthorizedEnd}, "
            + "#{newRedisBucket}, #{redisReadyEvidence}, "
            + "#{oldEntryIsolationEvidence}, #{recoveredRouteVersion}, "
            + "#{operator}, #{reason}, #{errorMessage}, #{createdAtMillis}, "
            + "#{updatedAtMillis}, #{activeScope}, CURRENT_TIMESTAMP(3))")
    int insert(SlotRecoverySessionEntity entity);

    /** 按会话 ID 查询完整快照。 */
    @Select("SELECT session_id AS sessionId, scene_id AS sceneId, "
            + "slot_id AS slotId, expected_epoch AS expectedEpoch, "
            + "expected_route_version AS expectedRouteVersion, "
            + "status AS status, db_authorized_end AS dbAuthorizedEnd, "
            + "new_redis_bucket AS newRedisBucket, "
            + "redis_ready_evidence AS redisReadyEvidence, "
            + "old_entry_isolation_evidence AS oldEntryIsolationEvidence, "
            + "recovered_route_version AS recoveredRouteVersion, "
            + "operator AS operator, reason AS reason, "
            + "error_message AS errorMessage, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, "
            + "recorded_at AS recordedAt "
            + "FROM id_slot_recovery_session WHERE session_id = #{sessionId}")
    SlotRecoverySessionEntity selectBySessionId(
            @Param("sessionId") String sessionId);

    /**
     * 条件推进会话状态。
     *
     * <p>active_scope 随目标状态一起更新。若目标终态释放占位，同一槽可以
     * 再创建新的恢复会话；非终态保持占位，防止并发编排。</p>
     */
    @Update("UPDATE id_slot_recovery_session SET "
            + "status = #{target.status}, "
            + "redis_ready_evidence = #{target.redisReadyEvidence}, "
            + "old_entry_isolation_evidence = "
            + "#{target.oldEntryIsolationEvidence}, "
            + "recovered_route_version = #{target.recoveredRouteVersion}, "
            + "error_message = #{target.errorMessage}, "
            + "updated_at_millis = #{target.updatedAtMillis}, "
            + "active_scope = #{target.activeScope} "
            + "WHERE session_id = #{sessionId} "
            + "AND status = #{expectedStatus}")
    int update(@Param("sessionId") String sessionId,
               @Param("expectedStatus") String expectedStatus,
               @Param("target") SlotRecoverySessionEntity target);

    /** 条件查询列表，按创建时间倒序返回。 */
    @Select("<script>"
            + "SELECT session_id AS sessionId, scene_id AS sceneId, "
            + "slot_id AS slotId, expected_epoch AS expectedEpoch, "
            + "expected_route_version AS expectedRouteVersion, "
            + "status AS status, db_authorized_end AS dbAuthorizedEnd, "
            + "new_redis_bucket AS newRedisBucket, "
            + "redis_ready_evidence AS redisReadyEvidence, "
            + "old_entry_isolation_evidence AS oldEntryIsolationEvidence, "
            + "recovered_route_version AS recoveredRouteVersion, "
            + "operator AS operator, reason AS reason, "
            + "error_message AS errorMessage, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, "
            + "recorded_at AS recordedAt "
            + "FROM id_slot_recovery_session "
            + "<where>"
            + "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>"
            + "<if test='slotId != null'>AND slot_id = #{slotId}</if>"
            + "<if test='status != null'>AND status = #{status}</if>"
            + "</where>"
            + "ORDER BY created_at_millis DESC, session_id DESC "
            + "LIMIT #{limit}"
            + "</script>")
    List<SlotRecoverySessionEntity> list(SlotRecoverySessionQuery query);
}
