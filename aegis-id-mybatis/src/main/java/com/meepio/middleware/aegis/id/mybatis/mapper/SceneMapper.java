package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.SceneEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 场景表的 MyBatis Mapper。
 *
 * <p>查询 SQL 显式使用列别名映射到驼峰字段，不依赖全局
 * {@code mapUnderscoreToCamelCase} 配置，方便应用沿用自己的 MyBatis 设置。</p>
 */
public interface SceneMapper {

    @Insert("INSERT INTO id_scene (scene_id, mode, id_layout_version, "
            + "initial_local_seq, scene_status, owner_app, created_at, updated_at) "
            + "VALUES (#{sceneId}, #{mode}, #{idLayoutVersion}, #{initialLocalSeq}, "
            + "#{sceneStatus}, #{ownerApp}, #{createdAt}, #{updatedAt})")
    int insert(SceneEntity scene);

    @Select("SELECT scene_id AS sceneId, mode AS mode, "
            + "id_layout_version AS idLayoutVersion, "
            + "initial_local_seq AS initialLocalSeq, scene_status AS sceneStatus, "
            + "owner_app AS ownerApp, created_at AS createdAt, updated_at AS updatedAt "
            + "FROM id_scene WHERE scene_id = #{sceneId}")
    SceneEntity selectBySceneId(@Param("sceneId") String sceneId);

    /**
     * 以行锁读取场景，保证创建槽、授权和关闭操作看到同一份权威状态。
     *
     * <p>必须在 Spring 事务内调用；事务边界由 MyBatisAegisIdAuthority 统一控制。</p>
     */
    @Select("SELECT scene_id AS sceneId, mode AS mode, "
            + "id_layout_version AS idLayoutVersion, "
            + "initial_local_seq AS initialLocalSeq, scene_status AS sceneStatus, "
            + "owner_app AS ownerApp, created_at AS createdAt, updated_at AS updatedAt "
            + "FROM id_scene WHERE scene_id = #{sceneId} FOR UPDATE")
    SceneEntity selectBySceneIdForUpdate(@Param("sceneId") String sceneId);

    @Update("UPDATE id_scene SET scene_status = #{newStatus}, "
            + "updated_at = #{updatedAt} WHERE scene_id = #{sceneId} "
            + "AND scene_status = #{oldStatus}")
    int updateStatus(@Param("sceneId") String sceneId,
                     @Param("oldStatus") String oldStatus,
                     @Param("newStatus") String newStatus,
                     @Param("updatedAt") java.util.Date updatedAt);
}
