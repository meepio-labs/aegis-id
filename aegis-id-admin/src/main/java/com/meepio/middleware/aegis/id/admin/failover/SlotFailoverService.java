package com.meepio.middleware.aegis.id.admin.failover;

import com.meepio.middleware.aegis.id.admin.security.AdminPrincipal;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * 槽入口隔离与 DB_ONLY 代次切换编排服务。
 *
 * <p>该服务解决的是“提升 epoch 前旧入口必须真的隔离”的流程约束。它不是
 * 自动故障恢复器：隔离、前沿确认和审批都需要明确的操作证据。任何一步
 * 无法确认时，会话停在当前状态或进入 FAILED，不能靠重新提交覆盖证据。</p>
 *
 * <p>核心不变量：</p>
 * <ol>
 *   <li>会话只对 UNIQUE_TREND 槽生效，严格连号链路没有 Redis 拆段语义；</li>
 *   <li>expectedEpoch 在整个会话内不变，槽代次变化后必须新建会话；</li>
 *   <li>安全前沿只取证据最大值，只能向前，不能回收未确认尾部；</li>
 *   <li>promote 前必须先把会话推进到 PROMOTING，标记审批已被消费；</li>
 *   <li>底层权威状态始终以 DB 为准，会话字段不参与 CAS 条件以外的决策。</li>
 * </ol>
 */
public final class SlotFailoverService {

    /** 发号服务，用于冻结槽、读取权威状态和执行 epoch 提升。 */
    private final AegisIdService idService;

    /** 旧入口隔离适配器；生产必须提供真实适配器。 */
    private final SlotEntryIsolationManager isolationManager;

    /** 会话存储；生产推荐 MyBatis 实现，保证跨进程恢复证据。 */
    private final SlotFailoverStore store;

    /** 时间来源；测试可注入固定时间，生产使用系统时钟。 */
    private final LongSupplier clock;

    public SlotFailoverService(AegisIdService idService,
                               SlotEntryIsolationManager isolationManager,
                               SlotFailoverStore store) {
        this(idService, isolationManager, store,
                new LongSupplier() {
                    @Override
                    public long getAsLong() {
                        return System.currentTimeMillis();
                    }
                });
    }

    /** 测试或宿主自定义时间源使用的完整构造器。 */
    public SlotFailoverService(AegisIdService idService,
                               SlotEntryIsolationManager isolationManager,
                               SlotFailoverStore store,
                               LongSupplier clock) {
        if (idService == null) {
            throw new IllegalArgumentException("idService must not be null");
        }
        if (isolationManager == null) {
            throw new IllegalArgumentException(
                    "isolationManager must not be null");
        }
        if (store == null) {
            throw new IllegalArgumentException("store must not be null");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock must not be null");
        }
        this.idService = idService;
        this.isolationManager = isolationManager;
        this.store = store;
        this.clock = clock;
    }

    /**
     * 开始一次故障切换编排。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验操作员、原因、槽范围和 expectedEpoch；</li>
     *   <li>确认场景是 ACTIVE 的 UNIQUE_TREND 场景；</li>
     *   <li>拒绝同槽已有未终态会话，避免两个入口同时恢复；</li>
     *   <li>冻结槽，停止新的授权和补段；</li>
     *   <li>写 FROZEN 会话，保存当时的 DB authorizedEnd。</li>
     * </ol>
     *
     * <p>如果进程在冻结成功但会话落库前崩溃，槽会保持 FROZEN。这是安全
     * 方向的副作用；操作员可以重新开始一个会话。</p>
     */
    public synchronized SlotFailoverSession start(String sceneId,
                                                  int slotId,
                                                  long expectedEpoch,
                                                  AdminPrincipal principal,
                                                  String reason) {
        requireText(sceneId, "sceneId");
        requireText(reason, "reason");
        if (principal == null || isBlank(principal.getUserId())) {
            throw new IllegalArgumentException("principal must not be blank");
        }
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException(
                    "expectedEpoch must not be negative");
        }

        Scene scene = requireUniqueTrendScene(sceneId);
        if (slotId < 0 || slotId > scene.getLayout().maxSlotId()) {
            throw new IllegalArgumentException(
                    "slotId out of range for layout: " + slotId);
        }
        requireNoActiveSession(sceneId, slotId);

        SlotState before = idService.getSlotState(sceneId, slotId);
        requireEpoch(before, expectedEpoch);
        if (before.getRuntimeState() == SlotRuntimeState.DB_ONLY) {
            throw new IllegalStateException(
                    "slot is already DB_ONLY; create a new failover after recovery planning");
        }

        // Step 1：先冻结，再创建会话。冻结是安全动作，即使后续创建失败也
        // 宁可停止发号，不能继续扩大可能回退的边界。
        idService.freezeSlot(sceneId, slotId);
        SlotState frozen = idService.getSlotState(sceneId, slotId);
        requireEpoch(frozen, expectedEpoch);
        if (frozen.getRuntimeState() != SlotRuntimeState.FROZEN) {
            throw new IllegalStateException(
                    "slot is not frozen after freeze action");
        }

        // Step 2：保存创建时的权威边界。这个值只是证据；后续仍会实时读 DB。
        SlotFailoverSession session = SlotFailoverSession.frozen(
                UUID.randomUUID().toString(), sceneId, slotId,
                expectedEpoch, frozen.getAuthorizedEnd(),
                principal.getUserId(), reason, clock.getAsLong());
        if (!store.insert(session)) {
            throw new IllegalStateException(
                    "slot failover session already exists: "
                            + session.getSessionId());
        }
        return session;
    }

    /**
     * 执行并验证旧入口隔离。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>会话必须是 FROZEN，且槽仍在 expectedEpoch；</li>
     *   <li>调用隔离适配器，取得可审计证据；</li>
     *   <li>适配器必须独立 verify 通过，verified=false 时停留在 FROZEN；</li>
     *   <li>CAS 推进 FROZEN -> ISOLATED，并保存隔离器确认前沿。</li>
     * </ol>
     */
    public synchronized SlotFailoverSession isolate(String sessionId,
                                                    String evidence,
                                                    Long confirmedFrontier) {
        requireText(sessionId, "sessionId");
        requireText(evidence, "isolation evidence");
        if (confirmedFrontier != null && confirmedFrontier < 0) {
            throw new IllegalArgumentException(
                    "confirmedFrontier must not be negative");
        }

        SlotFailoverSession current = requireSession(sessionId);
        requireStatus(current, SlotFailoverStatus.FROZEN);
        SlotState slot = requireCurrentSlot(current);

        SlotEntryIsolationCommand command = new SlotEntryIsolationCommand(
                current.getSceneId(), current.getSlotId(),
                current.getExpectedEpoch(), current.getOperator(),
                current.getReason(), evidence, confirmedFrontier);
        SlotEntryIsolationResult result = isolationManager.isolate(command);
        if (result == null || isBlank(result.getEvidence())
                || !result.isVerified()) {
            // 不更新会话：FROZEN 是安全的等待状态，允许操作员补充正确证据。
            throw new IllegalStateException(
                    "slot entry isolation is not verified");
        }
        boolean verified = isolationManager.verify(
                current.getSceneId(), slot.getSlotId(),
                current.getExpectedEpoch(), result.getEvidence());
        if (!verified) {
            throw new IllegalStateException(
                    "slot entry isolation verification failed");
        }

        SlotFailoverSession target = current.withIsolation(
                result.getEvidence(), result.getConfirmedFrontier(),
                clock.getAsLong());
        if (!store.update(sessionId, SlotFailoverStatus.FROZEN, target)) {
            throw new IllegalStateException(
                    "slot failover session changed during isolation");
        }
        return target;
    }

    /**
     * 收集安全前沿。
     *
     * <p>安全前沿不采用平均值或经验偏移，只取可证明证据的最大值：</p>
     * <pre>
     * max(DB authorized_end, isolation frontier, operator safe end)
     * </pre>
     *
     * <p>若操作员无法证明某个尾部已经使用，应该把它作为 operatorSafeEnd
     * 越过，随后按永久跳号处理，而不是尝试回收。</p>
     */
    public synchronized SlotFailoverSession collectFrontier(
            String sessionId, Long operatorSafeEnd) {
        requireText(sessionId, "sessionId");
        if (operatorSafeEnd != null && operatorSafeEnd < 0) {
            throw new IllegalArgumentException(
                    "operatorSafeEnd must not be negative");
        }

        SlotFailoverSession current = requireSession(sessionId);
        requireStatus(current, SlotFailoverStatus.ISOLATED);
        Scene scene = requireUniqueTrendScene(current.getSceneId());
        SlotState slot = requireCurrentSlot(current);
        if (operatorSafeEnd != null
                && operatorSafeEnd > scene.getLayout().maxSequence()) {
            throw new IllegalArgumentException(
                    "operatorSafeEnd exceeds sequence capacity");
        }

        // Step 1：合并所有已证明前沿。当前 DB 边界必须参与取最大值，
        // 防止会话创建后其他流程合法推进过授权边界。
        long safeEnd = Math.max(current.getSafeAuthorizedEnd(),
                slot.getAuthorizedEnd());
        if (current.getIsolatedFrontier() != null) {
            safeEnd = Math.max(safeEnd, current.getIsolatedFrontier());
        }
        if (operatorSafeEnd != null) {
            safeEnd = Math.max(safeEnd, operatorSafeEnd);
        }
        if (safeEnd < slot.getAuthorizedEnd()) {
            // 该分支理论上不可达，但保留显式检查：安全前沿一旦小于权威
            // 边界就是协议错误，不能靠回退 DB 掩盖。
            throw new IllegalStateException(
                    "safe frontier must not go backwards");
        }

        SlotFailoverSession target = current.withCollectedFrontier(
                operatorSafeEnd, safeEnd, clock.getAsLong());
        if (!store.update(sessionId, SlotFailoverStatus.ISOLATED, target)) {
            throw new IllegalStateException(
                    "slot failover session changed during frontier collection");
        }
        return target;
    }

    /**
     * 提升 epoch 并进入 DB_ONLY。
     *
     * <p>注意：审批单由控制层在调用本方法前消费。这里先把会话推进到
     * PROMOTING，是为了留下“审批已消费但 DB 提升结果未确认”的崩溃窗口
     * 证据；如果进程在该窗口崩溃，必须人工对账，不允许自动重试。</p>
     */
    public synchronized SlotFailoverSession promote(String sessionId) {
        requireText(sessionId, "sessionId");
        SlotFailoverSession current = requireSession(sessionId);
        requireStatus(current, SlotFailoverStatus.FRONTIER_COLLECTED);
        SlotState slot = requireCurrentSlot(current);
        if (slot.getRuntimeState() != SlotRuntimeState.FROZEN
                && slot.getRuntimeState() != SlotRuntimeState.SUSPECT) {
            throw new IllegalStateException(
                    "slot must be FROZEN or SUSPECT before promotion");
        }

        long safeEnd = Math.max(current.getSafeAuthorizedEnd(),
                slot.getAuthorizedEnd());
        SlotFailoverSession promoting = current.withPromoting(
                clock.getAsLong());
        if (!store.update(sessionId,
                SlotFailoverStatus.FRONTIER_COLLECTED, promoting)) {
            throw new IllegalStateException(
                    "slot failover session changed during promotion");
        }

        try {
            // DB 内部会再次校验 epoch、routeVersion、旧 authorizedEnd 和
            // 乐观锁版本；这里传 operator/reason 用于控制审计。
            SlotState promotedSlot = idService.promoteEpochToDbOnly(
                    current.getSceneId(), current.getSlotId(),
                    current.getExpectedEpoch(), safeEnd,
                    current.getOperator(), current.getReason());
            SlotFailoverSession promoted = promoting.withPromoted(
                    promotedSlot.getEpoch(), promotedSlot.getAuthorizedEnd(),
                    clock.getAsLong());
            if (!store.update(sessionId,
                    SlotFailoverStatus.PROMOTING, promoted)) {
                throw new IllegalStateException(
                        "slot was promoted but session could not be finalized");
            }
            return promoted;
        } catch (RuntimeException ex) {
            // 提升失败：保留异常证据。底层 DB 权威未被推进时，后续必须
            // 重新提交审批；不能把 FAILED 会话直接改回可执行状态。
            String message = ex.getMessage() == null
                    ? ex.getClass().getName() : ex.getMessage();
            store.update(sessionId, SlotFailoverStatus.PROMOTING,
                    promoting.withFailed(message, clock.getAsLong()));
            throw ex;
        }
    }

    /**
     * 取消提升前会话。
     *
     * <p>PROMOTING 不能取消，因为审批单已消费，且无法确定 DB 提升是否已经
     * 提交；PROMOTED 是成功终态。取消不会自动恢复槽，槽保持 FROZEN，
     * 是否 resume 需要独立的恢复流程。</p>
     */
    public synchronized SlotFailoverSession cancel(String sessionId,
                                                   String reason) {
        requireText(sessionId, "sessionId");
        requireText(reason, "cancel reason");
        SlotFailoverSession current = requireSession(sessionId);
        if (current.getStatus() != SlotFailoverStatus.FROZEN
                && current.getStatus() != SlotFailoverStatus.ISOLATED
                && current.getStatus() != SlotFailoverStatus.FRONTIER_COLLECTED) {
            throw new IllegalStateException(
                    "slot failover session cannot be canceled from "
                            + current.getStatus());
        }
        SlotFailoverSession target = current.withCanceled(
                clock.getAsLong());
        if (!store.update(sessionId, current.getStatus(), target)) {
            throw new IllegalStateException(
                    "slot failover session changed during cancel");
        }
        return target;
    }

    /** 查询单个会话；不存在时返回 null，由控制层映射 404。 */
    public SlotFailoverSession get(String sessionId) {
        return store.get(sessionId);
    }

    /** 按条件查询会话列表。 */
    public List<SlotFailoverSession> list(SlotFailoverQuery query) {
        return store.list(query);
    }

    private Scene requireUniqueTrendScene(String sceneId) {
        Scene scene = idService.getScene(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new IllegalStateException("scene is not active: " + sceneId);
        }
        if (scene.getMode() != IdMode.UNIQUE_TREND) {
            throw new IllegalStateException(
                    "slot failover only supports UNIQUE_TREND scenes");
        }
        return scene;
    }

    private void requireNoActiveSession(String sceneId, int slotId) {
        List<SlotFailoverSession> sessions = store.list(
                new SlotFailoverQuery(1000, sceneId, slotId, null));
        for (SlotFailoverSession session : sessions) {
            if (!session.isTerminal()) {
                throw new IllegalStateException(
                        "active slot failover session already exists: "
                                + session.getSessionId());
            }
        }
    }

    private SlotFailoverSession requireSession(String sessionId) {
        SlotFailoverSession session = store.get(sessionId);
        if (session == null) {
            throw new AegisIdException(
                    "slot failover session not found: " + sessionId);
        }
        return session;
    }

    private SlotState requireCurrentSlot(SlotFailoverSession session) {
        SlotState slot = idService.getSlotState(
                session.getSceneId(), session.getSlotId());
        requireEpoch(slot, session.getExpectedEpoch());
        return slot;
    }

    private static void requireEpoch(SlotState slot, long expectedEpoch) {
        if (slot.getEpoch() != expectedEpoch) {
            throw new IllegalStateException(
                    "stale failover epoch: expected=" + expectedEpoch
                            + ", actual=" + slot.getEpoch());
        }
    }

    private static void requireStatus(SlotFailoverSession session,
                                      SlotFailoverStatus expected) {
        if (session.getStatus() != expected) {
            throw new IllegalStateException(
                    "slot failover session must be " + expected
                            + ", actual=" + session.getStatus());
        }
    }

    private static void requireText(String value, String field) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
