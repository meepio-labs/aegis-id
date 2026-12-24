package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.SlotStateEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Date;
import java.util.List;

/**
 * 槽状态表的 MyBatis Mapper。
 *
 * <p>授权边界推进必须使用条件更新：同时校验 epoch、routeVersion、旧授权边界
 * 和乐观锁版本。任何条件不匹配都会返回 0，上层必须中止事务，不能重试覆盖。</p>
 */
public interface SlotStateMapper {

    @Insert("INSERT INTO id_slot_state (scene_id, slot_id, epoch, route_version, "
            + "authorized_end, runtime_state, owner, version, updated_at) "
            + "VALUES (#{sceneId}, #{slotId}, #{epoch}, #{routeVersion}, "
            + "#{authorizedEnd}, #{runtimeState}, #{owner}, #{version}, #{updatedAt})")
    int insert(SlotStateEntity slot);

    @Select("SELECT scene_id AS sceneId, slot_id AS slotId, epoch AS epoch, "
            + "route_version AS routeVersion, authorized_end AS authorizedEnd, "
            + "runtime_state AS runtimeState, owner AS owner, version AS version, "
            + "updated_at AS updatedAt FROM id_slot_state "
            + "WHERE scene_id = #{sceneId} AND slot_id = #{slotId}")
    SlotStateEntity selectBySceneAndSlot(@Param("sceneId") String sceneId,
                                         @Param("slotId") int slotId);

    /**
     * 管理后台查询场景下全部槽状态。
     *
     * <p>按 slot_id 排序，便于页面按逻辑槽顺序展示。V1 布局的槽上限为
     * 256，因此当前不需要槽分页；未来扩展布局时必须先升级该协议。</p>
     */
    @Select("SELECT scene_id AS sceneId, slot_id AS slotId, epoch AS epoch, "
            + "route_version AS routeVersion, authorized_end AS authorizedEnd, "
            + "runtime_state AS runtimeState, owner AS owner, version AS version, "
            + "updated_at AS updatedAt FROM id_slot_state "
            + "WHERE scene_id = #{sceneId} ORDER BY slot_id")
    List<SlotStateEntity> listBySceneId(@Param("sceneId") String sceneId);

    /**
     * 以行锁读取槽状态，用于授权和控制面操作。
     *
     * <p>行锁只解决当前 DB 内的并发，不解决 Redis 状态回退。Redis 回退必须通过
     * 冻结、提升 epoch 和新代次恢复处理。</p>
     */
    @Select("SELECT scene_id AS sceneId, slot_id AS slotId, epoch AS epoch, "
            + "route_version AS routeVersion, authorized_end AS authorizedEnd, "
            + "runtime_state AS runtimeState, owner AS owner, version AS version, "
            + "updated_at AS updatedAt FROM id_slot_state "
            + "WHERE scene_id = #{sceneId} AND slot_id = #{slotId} FOR UPDATE")
    SlotStateEntity selectBySceneAndSlotForUpdate(@Param("sceneId") String sceneId,
                                                  @Param("slotId") int slotId);

    @Update("UPDATE id_slot_state SET authorized_end = #{newAuthorizedEnd}, "
            + "version = version + 1, updated_at = #{updatedAt} "
            + "WHERE scene_id = #{sceneId} AND slot_id = #{slotId} "
            + "AND epoch = #{epoch} AND route_version = #{routeVersion} "
            + "AND authorized_end = #{expectedAuthorizedEnd} AND version = #{version}")
    int updateAuthorizedEnd(@Param("sceneId") String sceneId,
                            @Param("slotId") int slotId,
                            @Param("epoch") long epoch,
                            @Param("routeVersion") long routeVersion,
                            @Param("expectedAuthorizedEnd") long expectedAuthorizedEnd,
                            @Param("newAuthorizedEnd") long newAuthorizedEnd,
                            @Param("version") long version,
                            @Param("updatedAt") Date updatedAt);

    @Update("UPDATE id_slot_state SET runtime_state = #{newRuntimeState}, "
            + "version = version + 1, updated_at = #{updatedAt} "
            + "WHERE scene_id = #{sceneId} AND slot_id = #{slotId} "
            + "AND epoch = #{epoch} AND version = #{version}")
    int updateRuntimeState(@Param("sceneId") String sceneId,
                           @Param("slotId") int slotId,
                           @Param("epoch") long epoch,
                           @Param("version") long version,
                           @Param("newRuntimeState") String newRuntimeState,
                           @Param("updatedAt") Date updatedAt);

    /**
     * 故障切换专用条件更新：提升 epoch 与 routeVersion，并推进安全前沿。
     *
     * <p>WHERE 条件必须同时包含旧 epoch、旧 routeVersion、旧授权边界和
     * 乐观锁版本。任一字段被并发方修改都会返回 0，上层事务必须回滚。
     * 该 SQL 是 DB_ONLY 切换的核心 CAS，不允许拆成多次普通 UPDATE。</p>
     */
    @Update("UPDATE id_slot_state SET epoch = #{newEpoch}, "
            + "route_version = #{newRouteVersion}, authorized_end = #{newAuthorizedEnd}, "
            + "runtime_state = #{newRuntimeState}, version = version + 1, "
            + "updated_at = #{updatedAt} "
            + "WHERE scene_id = #{sceneId} AND slot_id = #{slotId} "
            + "AND epoch = #{expectedEpoch} AND route_version = #{expectedRouteVersion} "
            + "AND authorized_end = #{expectedAuthorizedEnd} AND version = #{version}")
    int promoteEpochToDbOnly(@Param("sceneId") String sceneId,
                             @Param("slotId") int slotId,
                             @Param("expectedEpoch") long expectedEpoch,
                             @Param("newEpoch") long newEpoch,
                             @Param("expectedRouteVersion") long expectedRouteVersion,
                             @Param("newRouteVersion") long newRouteVersion,
                             @Param("expectedAuthorizedEnd") long expectedAuthorizedEnd,
                             @Param("newAuthorizedEnd") long newAuthorizedEnd,
                             @Param("newRuntimeState") String newRuntimeState,
                             @Param("version") long version,
                             @Param("updatedAt") Date updatedAt);

    /**
     * DB_ONLY 恢复专用 CAS：同一 epoch 下推进 routeVersion 并切回 NORMAL。
     *
     * <p>恢复不提升 epoch，因为 DB_ONLY 代次的权威边界已经足够表达号码
     * 空间；但必须提升 routeVersion，防止旧 DB_ONLY 补段请求携带旧路由
     * 版本重新被 Redis 接受。WHERE 条件包含 epoch、routeVersion、DB_ONLY
     * 状态和乐观锁版本，任一不匹配都返回 0。</p>
     */
    @Update("UPDATE id_slot_state SET route_version = #{newRouteVersion}, "
            + "runtime_state = #{newRuntimeState}, version = version + 1, "
            + "updated_at = #{updatedAt} WHERE scene_id = #{sceneId} "
            + "AND slot_id = #{slotId} AND epoch = #{expectedEpoch} "
            + "AND route_version = #{expectedRouteVersion} "
            + "AND runtime_state = 'DB_ONLY' AND version = #{version}")
    int resumeSlotFromDbOnly(@Param("sceneId") String sceneId,
                             @Param("slotId") int slotId,
                             @Param("expectedEpoch") long expectedEpoch,
                             @Param("expectedRouteVersion") long expectedRouteVersion,
                             @Param("newRouteVersion") long newRouteVersion,
                             @Param("newRuntimeState") String newRuntimeState,
                             @Param("version") long version,
                             @Param("updatedAt") Date updatedAt);
}
