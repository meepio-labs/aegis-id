package com.meepio.middleware.aegis.id.admin.recovery;

import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationCommand;
import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationManager;
import com.meepio.middleware.aegis.id.admin.failover.SlotEntryIsolationResult;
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
 * DB_ONLY 槽恢复编排服务。
 *
 * <p>该服务把原先“单次直接调用恢复原语”的高危动作拆成可审计会话。它不
 * 负责探测 Redis 或关闭网络入口，而是强制两个独立适配器分别提供证据：</p>
 * <ul>
 *   <li>{@link RedisRecoveryReadinessManager}：新 Redis bucket 已可用；</li>
 *   <li>{@link SlotEntryIsolationManager}：旧 DB_ONLY 入口已物理隔离。</li>
 * </ul>
 *
 * <p>核心不变量：</p>
 * <ol>
 *   <li>只处理 ACTIVE 的 UNIQUE_TREND 且当前 DB_ONLY 的槽；</li>
 *   <li>expectedEpoch 与 expectedRouteVersion 在会话内不变；</li>
 *   <li>恢复不提升 epoch，不修改 authorized_end，只推进 routeVersion；</li>
 *   <li>当前代次未终态小批在权威恢复时废弃，未消费尾部永久跳号；</li>
 *   <li>RECOVERING 是审批已消费的崩溃窗口，进程宕机后必须人工对账；</li>
 *   <li>会话 start 不冻结槽，因为冻结会破坏 DB_ONLY 恢复身份。</li>
 * </ol>
 */
public final class SlotRecoveryService {

    /** 权威发号服务；只调用 DB 恢复原语和读取状态。 */
    private final AegisIdService idService;

    /** 新 Redis bucket 就绪探测适配器。 */
    private final RedisRecoveryReadinessManager readinessManager;

    /** 旧 DB_ONLY 入口隔离适配器。 */
    private final SlotEntryIsolationManager isolationManager;

    /** 恢复会话存储；生产必须使用可持久化实现。 */
    private final SlotRecoveryStore store;

    /** 时间来源；测试可注入固定时间。 */
    private final LongSupplier clock;

    public SlotRecoveryService(AegisIdService idService,
                               RedisRecoveryReadinessManager readinessManager,
                               SlotEntryIsolationManager isolationManager,
                               SlotRecoveryStore store) {
        this(idService, readinessManager, isolationManager, store,
                new LongSupplier() {
                    @Override
                    public long getAsLong() {
                        return System.currentTimeMillis();
                    }
                });
    }

    /** 完整构造器，供测试或宿主自定义时钟使用。 */
    public SlotRecoveryService(AegisIdService idService,
                               RedisRecoveryReadinessManager readinessManager,
                               SlotEntryIsolationManager isolationManager,
                               SlotRecoveryStore store,
                               LongSupplier clock) {
        if (idService == null) {
            throw new IllegalArgumentException("idService must not be null");
        }
        if (readinessManager == null) {
            throw new IllegalArgumentException(
                    "readinessManager must not be null");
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
        this.readinessManager = readinessManager;
        this.isolationManager = isolationManager;
        this.store = store;
        this.clock = clock;
    }

    /**
     * 开始一次 DB_ONLY 恢复编排。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验场景必须是 ACTIVE 的 UNIQUE_TREND；</li>
     *   <li>校验槽必须是 DB_ONLY，且 epoch / routeVersion 精确匹配；</li>
     *   <li>校验目标 Redis bucket 非空；</li>
     *   <li>创建 CREATED 会话并占用同槽唯一活跃占位。</li>
     * </ol>
     *
     * <p>这里刻意不调用 freezeSlot：权威恢复原语要求槽保持 DB_ONLY，
     * FROZEN 会被视为非法目标状态。发号入口是否扩大边界由 DB_ONLY 语义
     * 和旧入口隔离证据控制。</p>
     */
    public synchronized SlotRecoverySession start(String sceneId,
                                                  int slotId,
                                                  long expectedEpoch,
                                                  long expectedRouteVersion,
                                                  String newRedisBucket,
                                                  AdminPrincipal principal,
                                                  String reason) {
        requireText(sceneId, "sceneId");
        requireText(newRedisBucket, "newRedisBucket");
        requireText(reason, "reason");
        if (principal == null || isBlank(principal.getUserId())) {
            throw new IllegalArgumentException("principal must not be blank");
        }
        if (expectedEpoch < 0) {
            throw new IllegalArgumentException(
                    "expectedEpoch must not be negative");
        }
        if (expectedRouteVersion < 0) {
            throw new IllegalArgumentException(
                    "expectedRouteVersion must not be negative");
        }

        Scene scene = requireUniqueTrendScene(sceneId);
        if (slotId < 0 || slotId > scene.getLayout().maxSlotId()) {
            throw new IllegalArgumentException(
                    "slotId out of range for layout: " + slotId);
        }

        SlotState slot = requireDbOnlySlot(sceneId, slotId,
                expectedEpoch, expectedRouteVersion);
        SlotRecoverySession session = SlotRecoverySession.created(
                UUID.randomUUID().toString(), sceneId, slotId,
                expectedEpoch, expectedRouteVersion,
                slot.getAuthorizedEnd(), newRedisBucket.trim(),
                principal.getUserId(), reason, clock.getAsLong());
        if (!store.insert(session)) {
            throw new IllegalStateException(
                    "active slot recovery session already exists or "
                            + "sessionId conflicts: " + sceneId + ":" + slotId);
        }
        return session;
    }

    /**
     * 独立验证新 Redis bucket 并推进到 REDIS_READY。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>会话必须是 CREATED，槽身份仍精确匹配；</li>
     *   <li>构造就绪探测命令，operatorEvidence 可为空但真实适配器必须
     *       返回自己的探测证据；</li>
     *   <li>要求 verified=true、evidence 非空、bucket 完全一致；</li>
     *   <li>CAS 推进 CREATED -> REDIS_READY。</li>
     * </ol>
     */
    public synchronized SlotRecoverySession verifyRedis(String sessionId,
                                                        String operatorEvidence) {
        requireText(sessionId, "sessionId");
        SlotRecoverySession current = requireSession(sessionId);
        requireStatus(current, SlotRecoveryStatus.CREATED);
        requireDbOnlySlot(current.getSceneId(), current.getSlotId(),
                current.getExpectedEpoch(), current.getExpectedRouteVersion());

        RedisRecoveryReadinessCommand command =
                new RedisRecoveryReadinessCommand(
                        current.getSceneId(), current.getSlotId(),
                        current.getExpectedEpoch(),
                        current.getExpectedRouteVersion(),
                        current.getNewRedisBucket(), current.getOperator(),
                        current.getReason(), operatorEvidence);
        RedisRecoveryReadinessResult result =
                readinessManager.verify(command);
        if (result == null || !result.isVerified()
                || isBlank(result.getEvidence())
                || !current.getNewRedisBucket().equals(
                        result.getVerifiedBucket())) {
            // 不更新会话：CREATED 是安全等待状态，可补充证据后重新探测。
            throw new IllegalStateException(
                    "new redis bucket is not verified for recovery");
        }

        SlotRecoverySession target = current.withRedisReady(
                result.getEvidence(), clock.getAsLong());
        if (!store.update(sessionId, SlotRecoveryStatus.CREATED, target)) {
            throw new IllegalStateException(
                    "slot recovery session changed during redis verification");
        }
        return target;
    }

    /**
     * 隔离并验证旧 DB_ONLY 入口，推进到 OLD_ENTRY_ISOLATED。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>会话必须是 REDIS_READY，槽身份仍精确匹配；</li>
     *   <li>调用隔离适配器，取得代理变更、ACL 或连接封禁证据；</li>
     *   <li>适配器必须独立 verify 通过，不能信任 isolate 的内存返回值；</li>
     *   <li>CAS 推进 REDIS_READY -> OLD_ENTRY_ISOLATED。</li>
     * </ol>
     */
    public synchronized SlotRecoverySession isolateOldEntry(
            String sessionId, String evidence) {
        requireText(sessionId, "sessionId");
        requireText(evidence, "old entry isolation evidence");
        SlotRecoverySession current = requireSession(sessionId);
        requireStatus(current, SlotRecoveryStatus.REDIS_READY);
        SlotState slot = requireDbOnlySlot(current.getSceneId(),
                current.getSlotId(), current.getExpectedEpoch(),
                current.getExpectedRouteVersion());

        SlotEntryIsolationCommand command = new SlotEntryIsolationCommand(
                current.getSceneId(), current.getSlotId(),
                current.getExpectedEpoch(), current.getOperator(),
                current.getReason(), evidence, null);
        SlotEntryIsolationResult result = isolationManager.isolate(command);
        if (result == null || isBlank(result.getEvidence())
                || !result.isVerified()) {
            throw new IllegalStateException(
                    "old db-only entry isolation is not verified");
        }
        boolean verified = isolationManager.verify(
                current.getSceneId(), slot.getSlotId(),
                current.getExpectedEpoch(), result.getEvidence());
        if (!verified) {
            throw new IllegalStateException(
                    "old db-only entry isolation verification failed");
        }

        SlotRecoverySession target = current.withOldEntryIsolated(
                result.getEvidence(), clock.getAsLong());
        if (!store.update(sessionId, SlotRecoveryStatus.REDIS_READY, target)) {
            throw new IllegalStateException(
                    "slot recovery session changed during old entry isolation");
        }
        return target;
    }

    /**
     * 执行权威恢复。
     *
     * <p>审批单由控制层在调用本方法前一次性消费。服务先把会话推进到
     * RECOVERING，再调用 {@code resumeSlotFromDbOnly}，最后写 RECOVERED。</p>
     *
     * <p>三个可能的崩溃窗口语义：</p>
     * <ul>
     *   <li>审批消费后、会话 RECOVERING 前宕机：审批已消耗，会话停留在
     *       OLD_ENTRY_ISOLATED，必须人工重新申请；</li>
     *   <li>RECOVERING 中宕机：无法确定 DB 是否已提交，禁止自动重试；</li>
     *   <li>DB 已恢复但会话终态写入失败：槽可能已 NORMAL，必须以 DB 状态
     *       为准并人工修正会话证据。</li>
     * </ul>
     */
    public synchronized SlotRecoverySession recover(String sessionId) {
        requireText(sessionId, "sessionId");
        SlotRecoverySession current = requireSession(sessionId);
        requireStatus(current, SlotRecoveryStatus.OLD_ENTRY_ISOLATED);
        requireDbOnlySlot(current.getSceneId(), current.getSlotId(),
                current.getExpectedEpoch(), current.getExpectedRouteVersion());

        SlotRecoverySession recovering = current.withRecovering(
                clock.getAsLong());
        if (!store.update(sessionId,
                SlotRecoveryStatus.OLD_ENTRY_ISOLATED, recovering)) {
            throw new IllegalStateException(
                    "slot recovery session changed during recovery");
        }
        try {
            SlotState recoveredSlot = idService.resumeSlotFromDbOnly(
                    current.getSceneId(), current.getSlotId(),
                    current.getExpectedEpoch(),
                    current.getExpectedRouteVersion(),
                    current.getNewRedisBucket(), current.getOperator(),
                    current.getReason());
            if (recoveredSlot.getRuntimeState() != SlotRuntimeState.NORMAL
                    || recoveredSlot.getEpoch() != current.getExpectedEpoch()
                    || recoveredSlot.getRouteVersion()
                            <= current.getExpectedRouteVersion()) {
                throw new IllegalStateException(
                        "unexpected slot state after db-only recovery");
            }
            SlotRecoverySession recovered = recovering.withRecovered(
                    recoveredSlot.getRouteVersion(), clock.getAsLong());
            if (!store.update(sessionId,
                    SlotRecoveryStatus.RECOVERING, recovered)) {
                throw new IllegalStateException(
                        "slot was recovered but session could not be finalized");
            }
            return recovered;
        } catch (RuntimeException ex) {
            String message = ex.getMessage() == null
                    ? ex.getClass().getName() : ex.getMessage();
            store.update(sessionId, SlotRecoveryStatus.RECOVERING,
                    recovering.withFailed(message, clock.getAsLong()));
            throw ex;
        }
    }

    /**
     * 取消恢复前会话。
     *
     * <p>RECOVERING 不能取消：审批已消费，且无法确定权威恢复是否提交。
     * RECOVERED 是成功终态。取消后槽保持 DB_ONLY，不自动开放任何入口。</p>
     */
    public synchronized SlotRecoverySession cancel(String sessionId,
                                                   String reason) {
        requireText(sessionId, "sessionId");
        requireText(reason, "cancel reason");
        SlotRecoverySession current = requireSession(sessionId);
        if (current.getStatus() != SlotRecoveryStatus.CREATED
                && current.getStatus() != SlotRecoveryStatus.REDIS_READY
                && current.getStatus()
                        != SlotRecoveryStatus.OLD_ENTRY_ISOLATED) {
            throw new IllegalStateException(
                    "slot recovery session cannot be canceled from "
                            + current.getStatus());
        }
        SlotRecoverySession target = current.withCanceled(
                clock.getAsLong());
        if (!store.update(sessionId, current.getStatus(), target)) {
            throw new IllegalStateException(
                    "slot recovery session changed during cancel");
        }
        return target;
    }

    /** 查询单个会话；不存在时返回 null，由控制层映射 404。 */
    public SlotRecoverySession get(String sessionId) {
        return store.get(sessionId);
    }

    /** 按条件查询恢复会话。 */
    public List<SlotRecoverySession> list(SlotRecoveryQuery query) {
        return store.list(query);
    }

    /** 校验场景必须是 ACTIVE 的 UNIQUE_TREND；严格连号没有 DB_ONLY 语义。 */
    private Scene requireUniqueTrendScene(String sceneId) {
        Scene scene = idService.getScene(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new IllegalStateException(
                    "scene is not active: " + sceneId);
        }
        if (scene.getMode() != IdMode.UNIQUE_TREND) {
            throw new IllegalStateException(
                    "slot recovery only supports UNIQUE_TREND scenes");
        }
        return scene;
    }

    /**
     * 读取并校验槽仍处于会话锁定的 DB_ONLY 身份。
     *
     * <p>每个阶段都会重新执行该校验，避免会话创建后另一个入口提升 epoch
     * 或发布 routeVersion，导致旧会话继续执行高危动作。</p>
     */
    private SlotState requireDbOnlySlot(String sceneId, int slotId,
                                        long expectedEpoch,
                                        long expectedRouteVersion) {
        SlotState slot = idService.getSlotState(sceneId, slotId);
        if (slot == null) {
            throw new AegisIdException(
                    "slot not found: " + sceneId + ":" + slotId);
        }
        if (slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
            throw new IllegalStateException(
                    "slot must be DB_ONLY before recovery: "
                            + slot.getRuntimeState());
        }
        if (slot.getEpoch() != expectedEpoch
                || slot.getRouteVersion() != expectedRouteVersion) {
            throw new IllegalStateException(
                    "stale slot recovery identity: expectedEpoch="
                            + expectedEpoch + ", actualEpoch="
                            + slot.getEpoch() + ", expectedRouteVersion="
                            + expectedRouteVersion + ", actualRouteVersion="
                            + slot.getRouteVersion());
        }
        return slot;
    }

    private SlotRecoverySession requireSession(String sessionId) {
        SlotRecoverySession session = store.get(sessionId);
        if (session == null) {
            throw new AegisIdException(
                    "slot recovery session not found: " + sessionId);
        }
        return session;
    }

    private static void requireStatus(SlotRecoverySession session,
                                      SlotRecoveryStatus expected) {
        if (session.getStatus() != expected) {
            throw new IllegalStateException(
                    "slot recovery session must be " + expected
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
