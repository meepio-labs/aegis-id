package com.meepio.middleware.aegis.id.core;

import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import java.util.List;

/**
 * Aegis ID 的应用侧服务接口。
 *
 * <p>接口同时包含“接入管理”和“运行时发号”两类能力，便于当前工程基线在一个
 * 进程内完成协议验证。生产平台化后，管理能力应收敛到控制面服务，业务 SDK
 * 只保留 {@link #nextId(String, int)} 与必要的查询接口。</p>
 *
 * <p>实现必须遵守两个幂等边界：</p>
 * <ul>
 *   <li>{@code rangeId} 是 DB 大区间授权的幂等键，超时后只能用同一 ID 重试；</li>
 *   <li>{@code allocId} 是 Redis 小批领取的幂等键，请求发起前必须先持久化。</li>
 * </ul>
 */
public interface AegisIdService {
    /**
     * 创建发号场景。
     *
     * <p>模式、ID 布局和初始序列是场景契约，创建后不可修改。当前
     * {@code STRICT_CONTIGUOUS} 尚未实现，创建时会显式拒绝。</p>
     */
    Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                      long initialLocalSeq, String ownerApp);

    /**
     * 创建场景内的固定逻辑槽。
     *
     * <p>槽用于隔离号码空间。V1 布局中每个槽拥有独立 55 bit 序列，
     * 槽间不会重叠，但不同槽之间不承诺按发号时间全局递增。</p>
     */
    SlotState createSlot(String sceneId, int slotId, long epoch,
                         long routeVersion, String owner);

    /**
     * 幂等授权一个大区间。
     *
     * <p>授权必须与槽权威边界推进在同一 DB 事务内提交。同一
     * {@code rangeId} 重试时，若指纹不同必须拒绝，不能返回或创建另一个区间。</p>
     */
    RangeGrant authorize(String sceneId, int slotId, String rangeId,
                         long size, String owner, String requestFingerprint);

    /**
     * 幂等领取一个小批。
     *
     * <p>该方法表示“携带已经持久化的 allocId 请求原结果或重试”。
     * 实现不得在超时后生成新的 allocId。</p>
     */
    AllocObservation allocate(String sceneId, int slotId, String allocId,
                              int size, String consumer);

    /**
     * 从 JVM 本地缓冲返回下一个 ID。
     *
     * <p>这是热路径。正常运行时不应访问 DB；只有补段时才访问 Redis，
     * 只有 Redis 授权耗尽或故障恢复时才触发低频 DB 授权。</p>
     */
    long nextId(String sceneId, int slotId);

    /** 冻结槽：停止授权和补段，已合法拆出的存量按策略处理。 */
    void freezeSlot(String sceneId, int slotId);

    /** 恢复槽到 NORMAL；必须由控制面确认故障原因后调用。 */
    void resumeSlot(String sceneId, int slotId);

    /**
     * 从 DB_ONLY 受控恢复到 NORMAL。
     *
     * <p>调用方必须已经确认新的 Redis bucket 可用且旧 DB_ONLY 入口停止。
     * 该方法会发布新 routeVersion 并废弃当前代次未终态小批授权，未消费
     * 尾部永久跳号，不能重新安装到 Redis。</p>
     */
    SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                                   long expectedEpoch, long expectedRouteVersion,
                                   String newRedisBucket, String operator,
                                   String reason);

    /**
     * 提升 epoch 并进入 DB_ONLY 故障恢复模式。
     *
     * <p>仅允许控制面调用。该方法会关闭旧路由、废弃旧代次未终态授权，
     * 并把权威前沿推进到 {@code safeAuthorizedEnd}。安全前沿必须覆盖
     * 所有可能已经预占或返回的尾部；无法确认的部分按永久跳号处理。</p>
     */
    SlotState promoteEpochToDbOnly(String sceneId, int slotId, long expectedEpoch,
                                  long safeAuthorizedEnd, String operator, String reason);

    /** 关闭场景：只读并保留审计，不释放或复用号码空间。 */
    void closeScene(String sceneId);

    Scene getScene(String sceneId);

    /**
     * 分页查询场景契约。
     *
     * <p>该查询只用于控制面展示，不参与发号热路径。实现必须先校验
     * {@link SceneQuery}，并返回稳定排序后的当前页数据。</p>
     */
    List<Scene> listScenes(SceneQuery query);

    /**
     * 查询场景下全部槽状态。
     *
     * <p>V1 不给槽列表分页，因为一个场景的槽上限受布局约束（V1 为 256）。
     * 若未来布局支持大规模槽，必须先补充分页协议，不能沿用全量列表。</p>
     */
    List<SlotState> listSlots(String sceneId);

    SlotState getSlotState(String sceneId, int slotId);

    RangeGrant getRangeGrant(String rangeId);

    AllocObservation getAllocObservation(String allocId);

    List<RangeGrant> listRangeGrants(String sceneId);

    List<AllocObservation> listAllocObservations(String sceneId);
}
