package com.meepio.middleware.aegis.id.admin.audit.mapper;

import com.meepio.middleware.aegis.id.admin.audit.entity.AdminAuditRecordEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 管理审计表的 MyBatis Mapper。
 *
 * <p>写入必须由 {@code MyBatisAdminAuditRecorder} 包裹在 Spring 事务内，
 * 先计算 recordSeq 再插入，避免同一 operationId 的快照序号冲突。</p>
 */
public interface AdminAuditRecordMapper {

    /** 追加一条审计快照。 */
    @Insert("INSERT INTO id_admin_audit_record (operation_id, record_seq, "
            + "operation_type, scene_id, slot_id, operator, principal_source, "
            + "reason, status, timestamp_millis, message, recorded_at) VALUES ("
            + "#{operationId}, #{recordSeq}, #{operationType}, #{sceneId}, "
            + "#{slotId}, #{operator}, #{principalSource}, #{reason}, #{status}, "
            + "#{timestampMillis}, #{message}, #{recordedAt})")
    int insert(AdminAuditRecordEntity record);

    /** 查询同一 operationId 的最大快照序号；不存在时返回 null。 */
    @Select("SELECT MAX(record_seq) FROM id_admin_audit_record "
            + "WHERE operation_id = #{operationId}")
    Integer selectMaxRecordSeq(@Param("operationId") String operationId);

    /** 查询指定 operationId 的最新快照，按 record_seq 倒序取第一条。 */
    @Select("SELECT operation_id AS operationId, record_seq AS recordSeq, "
            + "operation_type AS operationType, scene_id AS sceneId, "
            + "slot_id AS slotId, operator AS operator, "
            + "principal_source AS principalSource, reason AS reason, "
            + "status AS status, timestamp_millis AS timestampMillis, "
            + "message AS message, recorded_at AS recordedAt "
            + "FROM id_admin_audit_record WHERE operation_id = #{operationId} "
            + "ORDER BY record_seq DESC LIMIT 1")
    AdminAuditRecordEntity selectLatestByOperationId(
            @Param("operationId") String operationId);

    /**
     * 查询每个 operationId 的最新快照。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>先按 operationId 聚合最大 record_seq；</li>
     *   <li>再回表取完整快照；</li>
     *   <li>按业务时间倒序并应用 LIMIT。</li>
     * </ol>
     */
    @Select("SELECT r.operation_id AS operationId, r.record_seq AS recordSeq, "
            + "r.operation_type AS operationType, r.scene_id AS sceneId, "
            + "r.slot_id AS slotId, r.operator AS operator, "
            + "r.principal_source AS principalSource, r.reason AS reason, "
            + "r.status AS status, r.timestamp_millis AS timestampMillis, "
            + "r.message AS message, r.recorded_at AS recordedAt "
            + "FROM id_admin_audit_record r "
            + "JOIN (SELECT operation_id, MAX(record_seq) AS max_seq "
            + "FROM id_admin_audit_record GROUP BY operation_id) latest "
            + "ON r.operation_id = latest.operation_id "
            + "AND r.record_seq = latest.max_seq "
            + "ORDER BY r.timestamp_millis DESC, r.operation_id DESC "
            + "LIMIT #{limit}")
    List<AdminAuditRecordEntity> listLatest(@Param("limit") int limit);
}
