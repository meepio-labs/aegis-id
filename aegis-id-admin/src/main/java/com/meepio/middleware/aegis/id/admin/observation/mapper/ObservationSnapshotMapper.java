package com.meepio.middleware.aegis.id.admin.observation.mapper;

import com.meepio.middleware.aegis.id.admin.observation.entity.ObservationSnapshotEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 生产观测快照表的 MyBatis Mapper。
 *
 * <p>SQL 显式声明在注解中，不依赖 XML 扫描。查询按时间升序返回，趋势
 * 服务可以在同一实现下稳定计算窗口首末值和增量。</p>
 */
public interface ObservationSnapshotMapper {

    /** 插入快照；snapshotId 主键冲突时由数据库拒绝。 */
    @Insert("INSERT INTO id_observation_snapshot ("
            + "snapshot_id, scene_id, captured_at_millis, "
            + "reconciliation_history_available, failover_history_available, "
            + "recovery_history_available, confirmed_duplicate_count, "
            + "duplicate_risk_count, skip_session_count, "
            + "estimated_skipped_id_count, stalled_slot_count, "
            + "active_recovery_count, recovered_recovery_count, "
            + "max_recovery_latency_millis, capacity_warning_count, "
            + "capacity_critical_count, recorded_at) VALUES ("
            + "#{snapshotId}, #{sceneId}, #{capturedAtMillis}, "
            + "#{reconciliationHistoryAvailable}, #{failoverHistoryAvailable}, "
            + "#{recoveryHistoryAvailable}, #{confirmedDuplicateCount}, "
            + "#{duplicateRiskCount}, #{skipSessionCount}, "
            + "#{estimatedSkippedIdCount}, #{stalledSlotCount}, "
            + "#{activeRecoveryCount}, #{recoveredRecoveryCount}, "
            + "#{maxRecoveryLatencyMillis}, #{capacityWarningCount}, "
            + "#{capacityCriticalCount}, #{recordedAt})")
    int insert(ObservationSnapshotEntity entity);

    /** 按时间窗口查询，升序返回；sceneId 为空时查询全部快照。 */
    @Select("<script>"
            + "SELECT snapshot_id AS snapshotId, scene_id AS sceneId, "
            + "captured_at_millis AS capturedAtMillis, "
            + "reconciliation_history_available AS reconciliationHistoryAvailable, "
            + "failover_history_available AS failoverHistoryAvailable, "
            + "recovery_history_available AS recoveryHistoryAvailable, "
            + "confirmed_duplicate_count AS confirmedDuplicateCount, "
            + "duplicate_risk_count AS duplicateRiskCount, "
            + "skip_session_count AS skipSessionCount, "
            + "estimated_skipped_id_count AS estimatedSkippedIdCount, "
            + "stalled_slot_count AS stalledSlotCount, "
            + "active_recovery_count AS activeRecoveryCount, "
            + "recovered_recovery_count AS recoveredRecoveryCount, "
            + "max_recovery_latency_millis AS maxRecoveryLatencyMillis, "
            + "capacity_warning_count AS capacityWarningCount, "
            + "capacity_critical_count AS capacityCriticalCount, "
            + "recorded_at AS recordedAt "
            + "FROM id_observation_snapshot "
            + "WHERE captured_at_millis &gt;= #{fromMillis} "
            + "AND captured_at_millis &lt; #{toMillis} "
            + "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>"
            + " ORDER BY captured_at_millis ASC, snapshot_id ASC "
            + "LIMIT #{limit}"
            + "</script>")
    List<ObservationSnapshotEntity> list(
            @Param("sceneId") String sceneId,
            @Param("fromMillis") long fromMillis,
            @Param("toMillis") long toMillis,
            @Param("limit") int limit);
}
