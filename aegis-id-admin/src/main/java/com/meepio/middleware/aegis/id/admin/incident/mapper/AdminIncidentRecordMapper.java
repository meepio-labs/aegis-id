package com.meepio.middleware.aegis.id.admin.incident.mapper;

import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentQuery;
import com.meepio.middleware.aegis.id.admin.incident.entity.AdminIncidentRecordEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 管理事件表的 MyBatis Mapper。
 *
 * <p>SQL 全部使用注解显式声明，避免依赖 XML 扫描。插入依赖
 * {@code source_fingerprint} 唯一键；状态推进依赖 expected status 条件，
 * 保证并发控制面实例只有一个状态 CAS 会生效。</p>
 */
public interface AdminIncidentRecordMapper {

    /** 插入新的 OPEN 事件；eventId 或 sourceFingerprint 冲突时由数据库拒绝。 */
    @Insert("INSERT INTO id_admin_incident_record ("
            + "event_id, source_type, source_fingerprint, scene_id, slot_id, "
            + "severity, critical_codes, status, title, summary, "
            + "recommended_approval_type, recommendation_reason, ticket_id, "
            + "ticket_url, ticket_status, ticket_error, created_at_millis, "
            + "updated_at_millis, recorded_at) VALUES ("
            + "#{eventId}, #{sourceType}, #{sourceFingerprint}, #{sceneId}, "
            + "#{slotId}, #{severity}, #{criticalCodes}, #{status}, #{title}, "
            + "#{summary}, #{recommendedApprovalType}, #{recommendationReason}, "
            + "#{ticketId}, #{ticketUrl}, #{ticketStatus}, #{ticketError}, "
            + "#{createdAtMillis}, #{updatedAtMillis}, #{recordedAt})")
    int insert(AdminIncidentRecordEntity entity);

    /** 按事件 ID 查询完整快照。 */
    @Select("SELECT event_id AS eventId, source_type AS sourceType, "
            + "source_fingerprint AS sourceFingerprint, scene_id AS sceneId, "
            + "slot_id AS slotId, severity AS severity, "
            + "critical_codes AS criticalCodes, status AS status, "
            + "title AS title, summary AS summary, "
            + "recommended_approval_type AS recommendedApprovalType, "
            + "recommendation_reason AS recommendationReason, "
            + "ticket_id AS ticketId, ticket_url AS ticketUrl, "
            + "ticket_status AS ticketStatus, ticket_error AS ticketError, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, recorded_at AS recordedAt "
            + "FROM id_admin_incident_record WHERE event_id = #{eventId}")
    AdminIncidentRecordEntity selectByEventId(
            @Param("eventId") String eventId);

    /** 按来源指纹查询；不存在时返回 null。 */
    @Select("SELECT event_id AS eventId, source_type AS sourceType, "
            + "source_fingerprint AS sourceFingerprint, scene_id AS sceneId, "
            + "slot_id AS slotId, severity AS severity, "
            + "critical_codes AS criticalCodes, status AS status, "
            + "title AS title, summary AS summary, "
            + "recommended_approval_type AS recommendedApprovalType, "
            + "recommendation_reason AS recommendationReason, "
            + "ticket_id AS ticketId, ticket_url AS ticketUrl, "
            + "ticket_status AS ticketStatus, ticket_error AS ticketError, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, recorded_at AS recordedAt "
            + "FROM id_admin_incident_record "
            + "WHERE source_fingerprint = #{sourceFingerprint}")
    AdminIncidentRecordEntity selectBySourceFingerprint(
            @Param("sourceFingerprint") String sourceFingerprint);

    /**
     * 条件推进事件状态。
     *
     * <p>执行流程：先比较 expectedStatus，再写入 targetStatus 与更新时间。
     * 影响行数为 0 表示事件不存在或已被并发处理，调用方必须返回冲突。</p>
     */
    @Update("UPDATE id_admin_incident_record SET "
            + "status = #{targetStatus}, updated_at_millis = #{updatedAtMillis} "
            + "WHERE event_id = #{eventId} AND status = #{expectedStatus}")
    int updateStatus(@Param("eventId") String eventId,
                     @Param("expectedStatus") String expectedStatus,
                     @Param("targetStatus") String targetStatus,
                     @Param("updatedAtMillis") long updatedAtMillis);

    /**
     * 写入外部工单联动结果。
     *
     * <p>这里不检查事件状态：事件创建和工单发布可能交错发生，服务层会在
     * CLOSED 事件上阻止继续补发。update 条件只依赖事件存在性，避免丢失
     * 工单失败证据。</p>
     */
    @Update("UPDATE id_admin_incident_record SET "
            + "ticket_id = #{ticketId}, ticket_url = #{ticketUrl}, "
            + "ticket_status = #{ticketStatus}, ticket_error = #{ticketError}, "
            + "updated_at_millis = #{updatedAtMillis} "
            + "WHERE event_id = #{eventId}")
    int attachTicket(@Param("eventId") String eventId,
                     @Param("ticketId") String ticketId,
                     @Param("ticketUrl") String ticketUrl,
                     @Param("ticketStatus") String ticketStatus,
                     @Param("ticketError") String ticketError,
                     @Param("updatedAtMillis") long updatedAtMillis);

    /**
     * 条件查询事件列表。
     *
     * <p>动态条件来自控制层已校验的 query 对象；limit 由控制层限制在
     * 1～1000，避免一次请求扫描过多事件。</p>
     */
    @Select("<script>"
            + "SELECT event_id AS eventId, source_type AS sourceType, "
            + "source_fingerprint AS sourceFingerprint, scene_id AS sceneId, "
            + "slot_id AS slotId, severity AS severity, "
            + "critical_codes AS criticalCodes, status AS status, "
            + "title AS title, summary AS summary, "
            + "recommended_approval_type AS recommendedApprovalType, "
            + "recommendation_reason AS recommendationReason, "
            + "ticket_id AS ticketId, ticket_url AS ticketUrl, "
            + "ticket_status AS ticketStatus, ticket_error AS ticketError, "
            + "created_at_millis AS createdAtMillis, "
            + "updated_at_millis AS updatedAtMillis, recorded_at AS recordedAt "
            + "FROM id_admin_incident_record "
            + "<where>"
            + "<if test='sceneId != null'>AND scene_id = #{sceneId}</if>"
            + "<if test='slotId != null'>AND slot_id = #{slotId}</if>"
            + "<if test='status != null'>AND status = #{status}</if>"
            + "<if test='severity != null'>AND severity = #{severity}</if>"
            + "<if test='sourceType != null'>AND source_type = #{sourceType}</if>"
            + "</where>"
            + "ORDER BY created_at_millis DESC, event_id DESC LIMIT #{limit}"
            + "</script>")
    List<AdminIncidentRecordEntity> list(AdminIncidentQuery query);
}
