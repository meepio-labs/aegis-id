package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.RouteEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 槽路由表的 MyBatis Mapper。
 *
 * <p>路由记录只描述 Redis bucket 的发布历史，不能作为允许发号的充分条件。
 * 任何安装或领取操作仍必须校验 epoch、rangeId 与授权边界。</p>
 */
public interface RouteMapper {

    @Insert("INSERT INTO id_route (scene_id, slot_id, route_version, epoch, "
            + "redis_bucket, status, published_at) VALUES (#{sceneId}, #{slotId}, "
            + "#{routeVersion}, #{epoch}, #{redisBucket}, #{status}, #{publishedAt})")
    int insert(RouteEntity route);

    /**
     * 关闭指定代次与路由版本下的旧 Redis 入口。
     *
     * <p>该 UPDATE 是 DB 层的路由 fencing 记录：旧 route 不再是 ACTIVE，
     * 后续安装、补段请求必须携带新的 routeVersion 与 epoch 才能被接受。
     * 它不能物理关闭旧 Redis 连接，网络入口的隔离仍由代理或实例下线完成。</p>
     */
    @Update("UPDATE id_route SET status = 'CLOSED' "
            + "WHERE scene_id = #{sceneId} AND slot_id = #{slotId} "
            + "AND route_version = #{routeVersion} AND epoch = #{epoch} "
            + "AND status <> 'CLOSED'")
    int closeRoute(@Param("sceneId") String sceneId,
                   @Param("slotId") int slotId,
                   @Param("routeVersion") long routeVersion,
                   @Param("epoch") long epoch);
}
