package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.AllocObservationEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Date;
import java.util.List;

/**
 * 小批领取观测表的 MyBatis Mapper。
 *
 * <p>观测数据用于审计和对账。若 JVM 申领超时，应先按 {@code allocId}
 * 查询原结果；无法确认时冻结相关槽，不能生成新的 allocId 重试。</p>
 */
public interface AllocObservationMapper {

    @Insert("INSERT INTO id_alloc_observation (alloc_id, scene_id, slot_id, epoch, "
            + "range_id, start, end, consumer, request_fingerprint, observed_status, "
            + "collected_at) VALUES (#{allocId}, #{sceneId}, #{slotId}, #{epoch}, "
            + "#{rangeId}, #{start}, #{end}, #{consumer}, #{requestFingerprint}, "
            + "#{observedStatus}, #{collectedAt})")
    int insert(AllocObservationEntity observation);

    @Select("SELECT alloc_id AS allocId, scene_id AS sceneId, slot_id AS slotId, "
            + "epoch AS epoch, range_id AS rangeId, start AS start, end AS end, "
            + "consumer AS consumer, request_fingerprint AS requestFingerprint, "
            + "observed_status AS observedStatus, collected_at AS collectedAt "
            + "FROM id_alloc_observation WHERE alloc_id = #{allocId}")
    AllocObservationEntity selectByAllocId(@Param("allocId") String allocId);

    @Select("SELECT alloc_id AS allocId, scene_id AS sceneId, slot_id AS slotId, "
            + "epoch AS epoch, range_id AS rangeId, start AS start, end AS end, "
            + "consumer AS consumer, request_fingerprint AS requestFingerprint, "
            + "observed_status AS observedStatus, collected_at AS collectedAt "
            + "FROM id_alloc_observation WHERE scene_id = #{sceneId} "
            + "ORDER BY slot_id, epoch, start")
    List<AllocObservationEntity> listBySceneId(@Param("sceneId") String sceneId);

    @Update("UPDATE id_alloc_observation SET observed_status = #{observedStatus}, "
            + "collected_at = #{collectedAt} WHERE alloc_id = #{allocId}")
    int updateObservedStatus(@Param("allocId") String allocId,
                             @Param("observedStatus") String observedStatus,
                             @Param("collectedAt") Date collectedAt);
}
