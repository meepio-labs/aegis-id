package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.RangeGrantEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Date;
import java.util.List;

/**
 * 大区间授权表的 MyBatis Mapper。
 *
 * <p>{@code range_id} 是幂等键。插入授权记录和推进槽前沿必须在同一事务内完成；
 * 状态迁移必须带旧状态条件更新，防止并发状态机覆盖。</p>
 */
public interface RangeGrantMapper {

    @Insert("INSERT INTO id_range_grant (range_id, scene_id, slot_id, epoch, "
            + "start, end, owner, status, request_fingerprint, created_at, updated_at) "
            + "VALUES (#{rangeId}, #{sceneId}, #{slotId}, #{epoch}, #{start}, #{end}, "
            + "#{owner}, #{status}, #{requestFingerprint}, #{createdAt}, #{updatedAt})")
    int insert(RangeGrantEntity grant);

    @Select("SELECT range_id AS rangeId, scene_id AS sceneId, slot_id AS slotId, "
            + "epoch AS epoch, start AS start, end AS end, owner AS owner, "
            + "status AS status, request_fingerprint AS requestFingerprint, "
            + "created_at AS createdAt, updated_at AS updatedAt "
            + "FROM id_range_grant WHERE range_id = #{rangeId}")
    RangeGrantEntity selectByRangeId(@Param("rangeId") String rangeId);

    @Select("SELECT range_id AS rangeId, scene_id AS sceneId, slot_id AS slotId, "
            + "epoch AS epoch, start AS start, end AS end, owner AS owner, "
            + "status AS status, request_fingerprint AS requestFingerprint, "
            + "created_at AS createdAt, updated_at AS updatedAt "
            + "FROM id_range_grant WHERE scene_id = #{sceneId} "
            + "ORDER BY slot_id, epoch, start")
    List<RangeGrantEntity> listBySceneId(@Param("sceneId") String sceneId);

    @Update("UPDATE id_range_grant SET status = #{newStatus}, updated_at = #{updatedAt} "
            + "WHERE range_id = #{rangeId} AND status = #{oldStatus}")
    int updateStatus(@Param("rangeId") String rangeId,
                     @Param("oldStatus") String oldStatus,
                     @Param("newStatus") String newStatus,
                     @Param("updatedAt") Date updatedAt);

    /**
     * 代次切换时批量废弃旧 epoch 中尚未进入终态的授权。
     *
     * <p>GRANTED / INSTALLED / CONSUMING 表示旧代次仍可能被 Redis 或 JVM
     * 继续解释。DB_ONLY 切换后它们只能作为审计记录存在，未消费尾部永久
     * 跳过，不能重新安装或重新发放。</p>
     */
    @Update("UPDATE id_range_grant SET status = 'ABANDONED', "
            + "updated_at = #{updatedAt} WHERE scene_id = #{sceneId} "
            + "AND slot_id = #{slotId} AND epoch = #{epoch} "
            + "AND status IN ('GRANTED', 'INSTALLED', 'CONSUMING')")
    int abandonRangesForEpoch(@Param("sceneId") String sceneId,
                              @Param("slotId") int slotId,
                              @Param("epoch") long epoch,
                              @Param("updatedAt") Date updatedAt);
}
