package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.StrictSequenceEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 严格连号独立序列表的 Mapper。
 *
 * <p>所有改变 current_seq 的 SQL 都必须运行在业务事务内；
 * selectBySceneIdForUpdate 用来拿行锁，保证同一场景编号串行推进。</p>
 */
public interface StrictSequenceMapper {
    @Insert("INSERT INTO id_strict_sequence "
            + "(scene_id, current_seq, max_seq, status, created_at, updated_at) "
            + "VALUES (#{sceneId}, #{currentSeq}, #{maxSeq}, #{status}, "
            + "#{createdAt}, #{updatedAt})")
    int insert(StrictSequenceEntity entity);

    @Select("SELECT scene_id AS sceneId, current_seq AS currentSeq, "
            + "max_seq AS maxSeq, status AS status, created_at AS createdAt, "
            + "updated_at AS updatedAt FROM id_strict_sequence "
            + "WHERE scene_id = #{sceneId} FOR UPDATE")
    StrictSequenceEntity selectBySceneIdForUpdate(@Param("sceneId") String sceneId);

    @Select("SELECT scene_id AS sceneId, current_seq AS currentSeq, "
            + "max_seq AS maxSeq, status AS status, created_at AS createdAt, "
            + "updated_at AS updatedAt FROM id_strict_sequence "
            + "WHERE scene_id = #{sceneId}")
    StrictSequenceEntity selectBySceneId(@Param("sceneId") String sceneId);

    @Update("UPDATE id_strict_sequence SET current_seq = #{newSeq}, "
            + "updated_at = #{updatedAt} WHERE scene_id = #{sceneId} "
            + "AND current_seq = #{expectedSeq}")
    int updateCurrentSeq(@Param("sceneId") String sceneId,
                         @Param("expectedSeq") long expectedSeq,
                         @Param("newSeq") long newSeq,
                         @Param("updatedAt") java.util.Date updatedAt);

    @Update("UPDATE id_strict_sequence SET status = #{newStatus}, "
            + "updated_at = #{updatedAt} WHERE scene_id = #{sceneId} "
            + "AND status = #{oldStatus}")
    int updateStatus(@Param("sceneId") String sceneId,
                     @Param("oldStatus") String oldStatus,
                     @Param("newStatus") String newStatus,
                     @Param("updatedAt") java.util.Date updatedAt);
}
