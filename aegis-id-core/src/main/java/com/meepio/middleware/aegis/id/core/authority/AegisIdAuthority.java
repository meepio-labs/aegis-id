package com.meepio.middleware.aegis.id.core.authority;

import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import java.util.List;

/**
 * DB 权威仓储接口。
 *
 * <p>实现必须保证：authorize 与槽前沿推进在同一数据库事务内提交，range_id 幂等，
 * 且所有条件更新都检查 epoch、owner 或乐观锁版本。</p>
 */
public interface AegisIdAuthority {

    Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                      long initialLocalSeq, String ownerApp);

    SlotState createSlot(String sceneId, int slotId, long epoch,
                         long routeVersion, String owner);

    RangeGrant authorize(String sceneId, int slotId, String rangeId,
                         long size, String owner, String requestFingerprint);

    RangeGrant markRangeInstalled(String rangeId);

    RangeGrant markRangeConsuming(String rangeId);

    RangeGrant markRangeClosed(String rangeId);

    AllocObservation recordAllocation(AllocObservation observation);

    void freezeSlot(String sceneId, int slotId);

    void resumeSlot(String sceneId, int slotId);

    /**
     * 将 DB_ONLY 槽受控恢复到 NORMAL。
     *
     * <p>该方法不是普通 resume：它必须校验 DB_ONLY 代次和 routeVersion，
     * 在同一事务内废弃当前代次仍活跃的 DB_ONLY 小批授权，发布新的 ACTIVE
     * Redis 路由，并把槽状态切回 NORMAL。恢复不提升 epoch、不回收尾部、
     * 不降低 authorized_end；新的 NORMAL 授权必须从当前权威边界之后开始。</p>
     */
    SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                                   long expectedEpoch, long expectedRouteVersion,
                                   String newRedisBucket, String operator,
                                   String reason);

    /**
     * 将槽提升到新的发号代次，并进入受控 DB_ONLY 模式。
     *
     * <p>这是 Redis 故障恢复的控制面动作，不属于运行时热路径。调用方必须先
     * 停止旧 Redis 入口，并基于 DB 授权、Redis 观测和 JVM 预占末端计算
     * {@code safeAuthorizedEnd}。该值只能向前，不能小于当前权威边界；
     * 无法确认的尾部会被永久跳过，不允许回收。</p>
     *
     * <p>实现必须在同一事务内完成：</p>
     * <ol>
     *   <li>校验 {@code expectedEpoch} 与当前槽代次一致；</li>
     *   <li>校验安全前沿不回退、不越过 ID 布局容量；</li>
     *   <li>epoch 与 routeVersion 各自加一，并把槽状态置为 DB_ONLY；</li>
     *   <li>关闭旧路由，避免旧实例继续按旧 route 补段；</li>
     *   <li>废弃旧代次尚未终态的授权，未消费尾部永久跳过；</li>
     *   <li>写入控制操作审计。</li>
     * </ol>
     */
    SlotState promoteEpochToDbOnly(String sceneId, int slotId, long expectedEpoch,
                                   long safeAuthorizedEnd, String operator, String reason);

    void closeScene(String sceneId);

    Scene getScene(String sceneId);

    /**
     * 权威层分页查询场景。
     *
     * <p>实现应把过滤条件下推到数据库，并返回稳定排序。查询是只读操作，
     * 不改变授权边界或状态机。</p>
     */
    List<Scene> listScenes(SceneQuery query);

    /**
     * 权威层查询场景下全部槽。
     *
     * <p>sceneId 必须存在；未知场景应返回“not found”语义，不能伪装成
     * 空列表，避免管理后台误以为场景已创建但没有槽。</p>
     */
    List<SlotState> listSlots(String sceneId);

    SlotState getSlotState(String sceneId, int slotId);

    RangeGrant getRangeGrant(String rangeId);

    AllocObservation getAllocObservation(String allocId);

    List<RangeGrant> listRangeGrants(String sceneId);

    List<AllocObservation> listAllocObservations(String sceneId);
}
