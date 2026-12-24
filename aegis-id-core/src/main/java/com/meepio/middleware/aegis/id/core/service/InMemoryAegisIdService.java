package com.meepio.middleware.aegis.id.core.service;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版 Aegis ID 服务。
 *
 * <p>用于本地开发与协议测试；生产实现应使用 DB authority 与 Redis allocator 组合。</p>
 */
public final class InMemoryAegisIdService implements AegisIdService, AegisIdAuthority {
    private final AegisIdSettings settings;
    private final Map<String, Scene> scenes = new ConcurrentHashMap<String, Scene>();
    private final Map<String, SlotState> slots = new ConcurrentHashMap<String, SlotState>();
    private final Map<String, RangeGrant> grants = new ConcurrentHashMap<String, RangeGrant>();
    private final Map<String, AllocObservation> observations =
            new ConcurrentHashMap<String, AllocObservation>();

    public InMemoryAegisIdService(AegisIdSettings settings) {
        if (settings == null) {
            throw new AegisIdException("settings must not be null");
        }
        this.settings = settings;
    }

    @Override
    public synchronized Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                                           long initialLocalSeq, String ownerApp) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new AegisIdException("sceneId must not be empty");
        }
        if (mode != IdMode.UNIQUE_TREND) {
            throw new AegisIdException("STRICT_CONTIGUOUS is reserved for the independent serial path");
        }
        if (layout == null) {
            throw new AegisIdException("layout must not be null");
        }
        if (initialLocalSeq < 0L || initialLocalSeq > layout.maxSequence()) {
            throw new AegisIdException("initialLocalSeq out of range: " + initialLocalSeq);
        }
        if (scenes.containsKey(sceneId)) {
            throw new AegisIdException("scene already exists: " + sceneId);
        }
        Scene scene = new Scene(sceneId, mode, layout, initialLocalSeq, ownerApp);
        scenes.put(sceneId, scene);
        return scene;
    }

    @Override
    public synchronized SlotState createSlot(String sceneId, int slotId, long epoch,
                                              long routeVersion, String owner) {
        Scene scene = requireScene(sceneId);
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new AegisIdException("scene is not active: " + sceneId);
        }
        if (slotId < 0 || slotId > scene.getLayout().maxSlotId()) {
            throw new AegisIdException("slotId out of range: " + slotId);
        }
        String key = slotKey(sceneId, slotId);
        if (slots.containsKey(key)) {
            throw new AegisIdException("slot already exists: " + key);
        }
        SlotState slot = new SlotState(sceneId, slotId, epoch, routeVersion,
                scene.getInitialLocalSeq(), scene.getInitialLocalSeq(), owner);
        slots.put(key, slot);
        return slot;
    }

    @Override
    public synchronized RangeGrant authorize(String sceneId, int slotId, String rangeId,
                                              long size, String owner, String requestFingerprint) {
        Scene scene = requireScene(sceneId);
        SlotState slot = requireSlot(sceneId, slotId);
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new AegisIdException("scene is not active: " + sceneId);
        }
        if (slot.getRuntimeState() == SlotRuntimeState.FROZEN) {
            throw new AegisIdException("slot is frozen: " + slotKey(sceneId, slotId));
        }
        if (rangeId == null || rangeId.trim().isEmpty()) {
            throw new AegisIdException("rangeId must not be empty");
        }
        RangeGrant existing = grants.get(rangeId);
        if (existing != null) {
            // 同一 rangeId 只能在当前代次内幂等重放。epoch 提升后，
            // 旧代授权必须被拒绝，防止旧实例把废弃区间重新解释为可用。
            if (existing.getEpoch() != slot.getEpoch()) {
                throw new AegisIdException("stale epoch for rangeId: " + rangeId
                        + ", expected slot epoch=" + slot.getEpoch()
                        + ", range epoch=" + existing.getEpoch());
            }
            if (sameAuthorization(existing, sceneId, slotId, size, owner,
                    requestFingerprint)) {
                return existing;
            }
            throw new AegisIdException("rangeId conflict: " + rangeId);
        }
        if (size <= 0L) {
            throw new AegisIdException("size must be positive: " + size);
        }
        long start = slot.getAuthorizedEnd();
        long end = start + size;
        if (end < start || end > scene.getLayout().maxSequence()) {
            throw new AegisIdException("authorized range exceeds sequence capacity");
        }
        RangeGrant grant = new RangeGrant(rangeId, sceneId, slotId, slot.getEpoch(),
                start, end, owner, requestFingerprint);
        grants.put(rangeId, grant);
        slots.put(slotKey(sceneId, slotId), new SlotState(sceneId, slotId,
                slot.getEpoch(), slot.getRouteVersion(), slot.getRuntimeState(),
                slot.getCurrentSeq(), end, slot.getOwner(), slot.getVersion() + 1L));
        return grant;
    }

    @Override
    public synchronized AllocObservation allocate(String sceneId, int slotId, String allocId,
                                                    int size, String consumer) {
        Scene scene = requireScene(sceneId);
        SlotState slot = requireSlot(sceneId, slotId);
        RangeGrant grant = latestGrant(sceneId, slotId, slot.getEpoch());
        if (grant == null) {
            throw new AegisIdException("no granted range for slot: " + slotKey(sceneId, slotId));
        }
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new AegisIdException("scene is not active: " + sceneId);
        }
        if (slot.getRuntimeState() != SlotRuntimeState.NORMAL
                && slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
            throw new AegisIdException("slot is not allocatable: " + slot.getRuntimeState());
        }
        if (allocId == null || allocId.trim().isEmpty()) {
            throw new AegisIdException("allocId must not be empty");
        }
        AllocObservation existing = observations.get(allocId);
        if (existing != null) {
            if (sameAllocation(existing, sceneId, slotId, grant.getEpoch(),
                    grant.getRangeId(), consumer)) {
                return existing;
            }
            throw new AegisIdException("allocId conflict: " + allocId);
        }
        if (size <= 0) {
            throw new AegisIdException("size must be positive: " + size);
        }
        long start = slot.getCurrentSeq();
        long end = start + size;
        if (end < start || end > slot.getAuthorizedEnd()) {
            throw new AegisIdException("allocation exceeds authorized range");
        }
        AllocObservation observation = new AllocObservation(allocId, sceneId, slotId,
                grant.getEpoch(), grant.getRangeId(), start, end, consumer);
        observations.put(allocId, observation);
        slots.put(slotKey(sceneId, slotId), new SlotState(sceneId, slotId,
                slot.getEpoch(), slot.getRouteVersion(), slot.getRuntimeState(),
                end, slot.getAuthorizedEnd(), slot.getOwner(), slot.getVersion() + 1L));
        return observation;
    }

    @Override
    public synchronized RangeGrant markRangeInstalled(String rangeId) {
        return markRange(rangeId, RangeGrantStatus.INSTALLED);
    }

    @Override
    public synchronized RangeGrant markRangeConsuming(String rangeId) {
        return markRange(rangeId, RangeGrantStatus.CONSUMING);
    }

    @Override
    public synchronized RangeGrant markRangeClosed(String rangeId) {
        return markRange(rangeId, RangeGrantStatus.CLOSED);
    }

    @Override
    public synchronized AllocObservation recordAllocation(AllocObservation observation) {
        if (observation == null) {
            throw new AegisIdException("observation must not be null");
        }
        AllocObservation existing = observations.get(observation.getAllocId());
        if (existing != null) {
            if (!sameAllocation(existing, observation.getSceneId(), observation.getSlotId(),
                    observation.getEpoch(), observation.getRangeId(), observation.getConsumer())) {
                throw new AegisIdException("allocId conflict: " + observation.getAllocId());
            }
            return existing;
        }
        observations.put(observation.getAllocId(), observation);
        return observation;
    }

    @Override
    public synchronized long nextId(String sceneId, int slotId) {
        Scene scene = requireScene(sceneId);
        SlotState slot = requireSlot(sceneId, slotId);
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new AegisIdException("scene is not active: " + sceneId);
        }
        if (slot.getRuntimeState() != SlotRuntimeState.NORMAL
                && slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
            throw new AegisIdException("slot is not allocatable: " + slot.getRuntimeState());
        }
        long sequence = slot.getCurrentSeq();
        if (sequence >= slot.getAuthorizedEnd()) {
            throw new AegisIdException("slot exhausted: " + slotKey(sceneId, slotId));
        }
        slots.put(slotKey(sceneId, slotId), new SlotState(sceneId, slotId,
                slot.getEpoch(), slot.getRouteVersion(), slot.getRuntimeState(),
                sequence + 1L, slot.getAuthorizedEnd(), slot.getOwner(), slot.getVersion() + 1L));
        return scene.getLayout().encode(slotId, sequence);
    }

    @Override
    public synchronized void freezeSlot(String sceneId, int slotId) {
        SlotState slot = requireSlot(sceneId, slotId);
        slots.put(slotKey(sceneId, slotId), new SlotState(sceneId, slotId,
                slot.getEpoch(), slot.getRouteVersion(), SlotRuntimeState.FROZEN,
                slot.getCurrentSeq(), slot.getAuthorizedEnd(), slot.getOwner(),
                slot.getVersion() + 1L));
    }

    @Override
    public synchronized void resumeSlot(String sceneId, int slotId) {
        SlotState slot = requireSlot(sceneId, slotId);
        if (slot.getRuntimeState() != SlotRuntimeState.FROZEN) {
            throw new AegisIdException("slot is not frozen: " + slotKey(sceneId, slotId));
        }
        slots.put(slotKey(sceneId, slotId), new SlotState(sceneId, slotId,
                slot.getEpoch(), slot.getRouteVersion(), SlotRuntimeState.NORMAL,
                slot.getCurrentSeq(), slot.getAuthorizedEnd(), slot.getOwner(),
                slot.getVersion() + 1L));
    }

    /**
     * 内存版控制面：提升 epoch 并进入 DB_ONLY。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验调用方携带的 expectedEpoch，拒绝旧请求或重复提交；</li>
     *   <li>校验 safeAuthorizedEnd 不回退、不越过布局容量；</li>
     *   <li>把旧代授权置为 ABANDONED，未消费尾部永久跳过；</li>
     *   <li>提升 epoch / routeVersion，并把 currentSeq 与权威前沿推进到安全位置；</li>
     *   <li>返回 DB_ONLY 状态，供控制面确认新代身份。</li>
     * </ol>
     */
    @Override
    public synchronized SlotState promoteEpochToDbOnly(String sceneId, int slotId,
                                                       long expectedEpoch,
                                                       long safeAuthorizedEnd,
                                                       String operator, String reason) {
        Scene scene = requireScene(sceneId);
        SlotState slot = requireSlot(sceneId, slotId);
        if (operator == null || operator.trim().isEmpty()) {
            throw new AegisIdException("operator must not be empty");
        }
        if (slot.getEpoch() != expectedEpoch) {
            throw new AegisIdException("stale epoch: expected=" + expectedEpoch
                    + ", actual=" + slot.getEpoch());
        }
        if (slot.getRuntimeState() != SlotRuntimeState.FROZEN
                && slot.getRuntimeState() != SlotRuntimeState.SUSPECT) {
            throw new AegisIdException("slot must be FROZEN or SUSPECT before promotion: "
                    + slot.getRuntimeState());
        }
        if (safeAuthorizedEnd < slot.getAuthorizedEnd()) {
            throw new AegisIdException("safe authorized end must not go backwards");
        }
        if (safeAuthorizedEnd > scene.getLayout().maxSequence()) {
            throw new AegisIdException("safe authorized end exceeds sequence capacity");
        }

        long oldEpoch = slot.getEpoch();
        for (Map.Entry<String, RangeGrant> entry : grants.entrySet()) {
            RangeGrant grant = entry.getValue();
            if (sceneId.equals(grant.getSceneId()) && grant.getSlotId() == slotId
                    && grant.getEpoch() == oldEpoch
                    && grant.getStatus() != RangeGrantStatus.ABANDONED
                    && grant.getStatus() != RangeGrantStatus.CLOSED) {
                entry.setValue(new RangeGrant(grant.getRangeId(), grant.getSceneId(),
                        grant.getSlotId(), grant.getEpoch(), grant.getStart(), grant.getEnd(),
                        grant.getOwner(), grant.getRequestFingerprint(),
                        RangeGrantStatus.ABANDONED));
            }
        }

        SlotState promoted = new SlotState(sceneId, slotId, oldEpoch + 1L,
                slot.getRouteVersion() + 1L, SlotRuntimeState.DB_ONLY,
                safeAuthorizedEnd, safeAuthorizedEnd, slot.getOwner(),
                slot.getVersion() + 1L);
        slots.put(slotKey(sceneId, slotId), promoted);
        return promoted;
    }

    /**
     * 内存版 DB_ONLY 受控恢复，用于本地开发和管理 API 测试。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验槽必须是 DB_ONLY，且 epoch / routeVersion 精确匹配；</li>
     *   <li>废弃当前代次仍活跃的 DB_ONLY 小批授权，未消费尾部永久跳号；</li>
     *   <li>只提升 routeVersion，不提升 epoch、不回退 authorizedEnd；</li>
     *   <li>槽回到 NORMAL，后续新授权从当前权威边界之后开始。</li>
     * </ol>
     */
    @Override
    public synchronized SlotState resumeSlotFromDbOnly(
            String sceneId, int slotId, long expectedEpoch,
            long expectedRouteVersion, String newRedisBucket,
            String operator, String reason) {
        requireScene(sceneId);
        SlotState slot = requireSlot(sceneId, slotId);
        if (slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
            throw new AegisIdException(
                    "slot must be DB_ONLY before recovery: "
                            + slot.getRuntimeState());
        }
        if (slot.getEpoch() != expectedEpoch
                || slot.getRouteVersion() != expectedRouteVersion) {
            throw new AegisIdException("stale db-only recovery identity");
        }
        if (newRedisBucket == null || newRedisBucket.trim().isEmpty()) {
            throw new AegisIdException("new redis bucket must not be empty");
        }

        for (Map.Entry<String, RangeGrant> entry : grants.entrySet()) {
            RangeGrant grant = entry.getValue();
            if (sceneId.equals(grant.getSceneId())
                    && grant.getSlotId() == slotId
                    && grant.getEpoch() == slot.getEpoch()
                    && grant.getStatus() != RangeGrantStatus.ABANDONED
                    && grant.getStatus() != RangeGrantStatus.CLOSED) {
                entry.setValue(new RangeGrant(grant.getRangeId(),
                        grant.getSceneId(), grant.getSlotId(), grant.getEpoch(),
                        grant.getStart(), grant.getEnd(), grant.getOwner(),
                        grant.getRequestFingerprint(),
                        RangeGrantStatus.ABANDONED));
            }
        }

        SlotState recovered = new SlotState(sceneId, slotId, slot.getEpoch(),
                slot.getRouteVersion() + 1L, SlotRuntimeState.NORMAL,
                slot.getCurrentSeq(), slot.getAuthorizedEnd(), slot.getOwner(),
                slot.getVersion() + 1L);
        slots.put(slotKey(sceneId, slotId), recovered);
        return recovered;
    }

    @Override
    public synchronized void closeScene(String sceneId) {
        Scene scene = requireScene(sceneId);
        scenes.put(sceneId, new Scene(scene.getSceneId(), scene.getMode(), scene.getLayout(),
                scene.getInitialLocalSeq(), scene.getOwnerApp(), SceneStatus.CLOSED));
    }

    @Override
    public Scene getScene(String sceneId) {
        return scenes.get(sceneId);
    }

    /**
     * 内存实现的分页场景查询。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验分页参数；</li>
     *   <li>按 mode / status / ownerApp 过滤；</li>
     *   <li>按 sceneId 稳定排序，避免 ConcurrentHashMap 遍历顺序影响页面；</li>
     *   <li>执行 offset + limit 截取。</li>
     * </ol>
     */
    @Override
    public synchronized List<Scene> listScenes(SceneQuery query) {
        if (query == null) {
            throw new AegisIdException("query must not be null");
        }
        query.validate();
        String ownerApp = query.getOwnerApp();
        List<Scene> result = new ArrayList<Scene>();
        for (Scene scene : scenes.values()) {
            if (query.getMode() != null && scene.getMode() != query.getMode()) {
                continue;
            }
            if (query.getStatus() != null && scene.getStatus() != query.getStatus()) {
                continue;
            }
            if (ownerApp != null && !ownerApp.equals(scene.getOwnerApp())) {
                continue;
            }
            result.add(scene);
        }
        Collections.sort(result, new Comparator<Scene>() {
            @Override
            public int compare(Scene left, Scene right) {
                return left.getSceneId().compareTo(right.getSceneId());
            }
        });
        int fromIndex = Math.min(query.getOffset(), result.size());
        int toIndex = Math.min(fromIndex + query.getLimit(), result.size());
        return Collections.unmodifiableList(
                new ArrayList<Scene>(result.subList(fromIndex, toIndex)));
    }

    /**
     * 内存实现按场景列槽。
     *
     * <p>先校验 scene 存在，再按 slotId 排序。这样空场景和不存在场景
     * 能被管理后台区分，不会都表现成空列表。</p>
     */
    @Override
    public synchronized List<SlotState> listSlots(String sceneId) {
        requireScene(sceneId);
        List<SlotState> result = new ArrayList<SlotState>();
        for (SlotState slot : slots.values()) {
            if (sceneId.equals(slot.getSceneId())) {
                result.add(slot);
            }
        }
        Collections.sort(result, new Comparator<SlotState>() {
            @Override
            public int compare(SlotState left, SlotState right) {
                return Integer.compare(left.getSlotId(), right.getSlotId());
            }
        });
        return Collections.unmodifiableList(result);
    }

    @Override
    public SlotState getSlotState(String sceneId, int slotId) {
        return slots.get(slotKey(sceneId, slotId));
    }

    @Override
    public RangeGrant getRangeGrant(String rangeId) {
        return grants.get(rangeId);
    }

    @Override
    public AllocObservation getAllocObservation(String allocId) {
        return observations.get(allocId);
    }

    @Override
    public List<RangeGrant> listRangeGrants(String sceneId) {
        List<RangeGrant> result = new ArrayList<RangeGrant>();
        for (RangeGrant grant : grants.values()) {
            if (sceneId.equals(grant.getSceneId())) {
                result.add(grant);
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public List<AllocObservation> listAllocObservations(String sceneId) {
        List<AllocObservation> result = new ArrayList<AllocObservation>();
        for (AllocObservation observation : observations.values()) {
            if (sceneId.equals(observation.getSceneId())) {
                result.add(observation);
            }
        }
        return Collections.unmodifiableList(result);
    }

    private Scene requireScene(String sceneId) {
        Scene scene = scenes.get(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        return scene;
    }

    private SlotState requireSlot(String sceneId, int slotId) {
        SlotState slot = slots.get(slotKey(sceneId, slotId));
        if (slot == null) {
            throw new AegisIdException("slot not found: " + slotKey(sceneId, slotId));
        }
        return slot;
    }

    private RangeGrant latestGrant(String sceneId, int slotId, long epoch) {
        RangeGrant latest = null;
        for (RangeGrant grant : grants.values()) {
            if (sceneId.equals(grant.getSceneId()) && grant.getSlotId() == slotId
                    && grant.getEpoch() == epoch
                    && grant.getStatus() != RangeGrantStatus.ABANDONED
                    && grant.getStatus() != RangeGrantStatus.CLOSED) {
                if (latest == null || grant.getEnd() > latest.getEnd()) {
                    latest = grant;
                }
            }
        }
        return latest;
    }

    private RangeGrant markRange(String rangeId, RangeGrantStatus status) {
        RangeGrant grant = grants.get(rangeId);
        if (grant == null) {
            throw new AegisIdException("range grant not found: " + rangeId);
        }
        if (grant.getStatus() == RangeGrantStatus.ABANDONED
                || grant.getStatus() == RangeGrantStatus.CLOSED) {
            throw new AegisIdException("range is terminal: " + rangeId);
        }
        RangeGrant updated = new RangeGrant(grant.getRangeId(), grant.getSceneId(),
                grant.getSlotId(), grant.getEpoch(), grant.getStart(), grant.getEnd(),
                grant.getOwner(), grant.getRequestFingerprint(), status);
        grants.put(rangeId, updated);
        return updated;
    }

    private static boolean sameAuthorization(RangeGrant grant, String sceneId, int slotId,
                                             long size, String owner, String fingerprint) {
        return grant.getSceneId().equals(sceneId)
                && grant.getSlotId() == slotId
                && grant.getEnd() - grant.getStart() == size
                && grant.getOwner().equals(owner)
                && grant.getRequestFingerprint().equals(fingerprint);
    }

    private static boolean sameAllocation(AllocObservation observation, String sceneId,
                                           int slotId, long epoch, String rangeId,
                                           String consumer) {
        return observation.getSceneId().equals(sceneId)
                && observation.getSlotId() == slotId
                && observation.getEpoch() == epoch
                && observation.getRangeId().equals(rangeId)
                && observation.getConsumer().equals(consumer);
    }

    private static String slotKey(String sceneId, int slotId) {
        return sceneId + "#" + slotId;
    }
}
