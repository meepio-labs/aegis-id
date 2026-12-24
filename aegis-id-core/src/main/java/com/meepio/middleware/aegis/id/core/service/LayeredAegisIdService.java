package com.meepio.middleware.aegis.id.core.service;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntent;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntentStatus;
import com.meepio.middleware.aegis.id.core.intent.AllocationIntentStore;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntent;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntentStatus;
import com.meepio.middleware.aegis.id.core.intent.RangeAuthorizationIntentStore;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DB authority + Redis allocator + JVM 双缓冲的组合服务。
 *
 * <p>正常发号执行流程：</p>
 * <pre>
 * nextId(scene, slot)
 *   1. 校验场景 ACTIVE、槽 NORMAL/DB_ONLY
 *   2. 从 LocalBuffer.current 取一个槽内序列
 *   3. IdLayout.encode(slotId, sequence) 生成最终 ID
 *   4. current 剩余不足一半时，后台预取 next 号段
 * </pre>
 *
 * <p>补段执行流程：</p>
 * <pre>
 * allocateLocalSegment(scene, slot)
 *   1. 若同槽已有 pendingIntent，只允许用原 alloc_id 重试
 *   2. 读取 DB 槽状态，确定当前 epoch / route_version
 *   3. 找到当前代次可用的大区间 range
 *   4. 若 range 尚未安装，则先按 CAS 条件安装到 Redis
 *   5. 生成新的 alloc_id，并先把 REQUESTED 意图持久化到本地
 *   6. 携带完整身份调用 Redis Lua 原子拆段
 *   7. 成功后把意图改为 ALLOCATED，并向 DB 写入 alloc 观测
 * </pre>
 *
 * <p>故障语义：</p>
 * <ul>
 *   <li>Redis 调用抛异常时，请求可能已经成功，意图必须改成 UNCERTAIN；</li>
 *   <li>重启后只允许用原 alloc_id 查询或重试，禁止生成新 alloc_id 猜号；</li>
 *   <li>恢复出的旧号段只做审计，不重新进入 JVM 缓冲，未用尾部按永久跳号处理。</li>
 * </ul>
 */
public final class LayeredAegisIdService implements AegisIdService {
    /** DB 权威层：唯一允许创建契约、推进授权边界和写状态机的地方。 */
    private final AegisIdAuthority authority;

    /**
     * Redis 拆段层。
     *
     * <p>生产实现必须把 install/allocate 的身份校验、边界校验、游标推进和
     * alloc_id 写入放在同一个原子脚本中；它只能拆 DB 已授权区间。</p>
     */
    private final SegmentAllocator allocator;

    /**
     * 进程本地 alloc_id 意图存储。
     *
     * <p>必须在调用 Redis 前保存 REQUESTED 状态。这个文件是超时后能恢复
     * 同一 alloc_id 的前提；如果先请求后落盘，进程崩溃后将无法安全判断
     * 原请求是否已经拆出区间。</p>
     */
    private final AllocationIntentStore intentStore;

    /** JVM 每次从 Redis 拆出的小批大小；只影响补段频率，不影响唯一性。 */
    private final int allocBatchSize;

    /** 当前 JVM 消费者身份，用于 alloc 观测、审计和意图归属判断。 */
    private final String consumer;

    /**
     * 进程本地 range_id 意图存储。
     *
     * <p>该字段允许为空：直接构造旧构造器时保持原有行为，供测试或自定义
     * 控制面使用。生产 MYBATIS_REDIS 装配必须传入非空实现，确保调用 DB
     * authorize 前先持久化 rangeId，DB 响应丢失后才能用同一 rangeId 恢复。</p>
     */
    private final RangeAuthorizationIntentStore rangeIntentStore;

    /**
     * scene + slot 到本地双缓冲的映射。
     *
     * <p>key 格式为 {@code sceneId + "#" + slotId}。当前实现按槽隔离，
     * 避免不同槽之间共享 cursor 或 pendingIntent。方法级 synchronized 保证
     * 一个服务实例内同槽只有一个补段请求。</p>
     */
    private final Map<String, LocalBuffer> buffers = new HashMap<String, LocalBuffer>();

    public LayeredAegisIdService(AegisIdAuthority authority, SegmentAllocator allocator,
                                 AllocationIntentStore intentStore, int allocBatchSize,
                                 String consumer) {
        this(authority, allocator, intentStore, allocBatchSize, consumer, null);
    }

    /**
     * 创建带 range_id 意图恢复能力的分层服务。
     *
     * @param rangeIntentStore range 授权意图存储；生产模式建议必须提供
     */
    public LayeredAegisIdService(AegisIdAuthority authority, SegmentAllocator allocator,
                                 AllocationIntentStore intentStore, int allocBatchSize,
                                 String consumer,
                                 RangeAuthorizationIntentStore rangeIntentStore) {
        if (authority == null) {
            throw new AegisIdException("authority must not be null");
        }
        if (allocator == null) {
            throw new AegisIdException("allocator must not be null");
        }
        if (intentStore == null) {
            throw new AegisIdException("intentStore must not be null");
        }
        if (allocBatchSize <= 0) {
            throw new AegisIdException("allocBatchSize must be positive");
        }
        if (consumer == null || consumer.trim().isEmpty()) {
            throw new AegisIdException("consumer must not be empty");
        }
        this.authority = authority;
        this.allocator = allocator;
        this.intentStore = intentStore;
        this.allocBatchSize = allocBatchSize;
        this.consumer = consumer;
        this.rangeIntentStore = rangeIntentStore;
    }

    @Override
    public Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                             long initialLocalSeq, String ownerApp) {
        return authority.createScene(sceneId, mode, layout, initialLocalSeq, ownerApp);
    }

    @Override
    public SlotState createSlot(String sceneId, int slotId, long epoch,
                                long routeVersion, String owner) {
        return authority.createSlot(sceneId, slotId, epoch, routeVersion, owner);
    }

    @Override
    public RangeGrant authorize(String sceneId, int slotId, String rangeId,
                                long size, String owner, String requestFingerprint) {
        RangeAuthorizationIntent existingIntent = null;
        if (rangeIntentStore != null) {
            // 第 1 步：先按 rangeId 查询本地意图。所有重试必须复用同一 rangeId。
            existingIntent = rangeIntentStore.load(rangeId);
            if (existingIntent != null) {
                if (!existingIntent.sameRequest(sceneId, slotId, size, owner,
                        requestFingerprint)) {
                    throw new AegisIdException("range intent conflict: " + rangeId);
                }
            } else {
                // 第 2 步：请求 DB 前必须先落盘 REQUESTED。若这里失败，
                // 禁止继续调用 DB，否则响应丢失后无法安全恢复该 rangeId。
                rangeIntentStore.save(new RangeAuthorizationIntent(rangeId, sceneId,
                        slotId, size, owner, requestFingerprint,
                        RangeAuthorizationIntentStatus.REQUESTED));
            }
        }

        try {
            // 第 3 步：调用 DB 幂等授权。DB 内 rangeId 唯一，重复请求返回原授权。
            RangeGrant grant = authority.authorize(sceneId, slotId, rangeId, size,
                    owner, requestFingerprint);
            if (rangeIntentStore != null) {
                // 第 4 步：DB 返回后把本地意图推进为 GRANTED。
                rangeIntentStore.save(new RangeAuthorizationIntent(rangeId, sceneId,
                        slotId, size, owner, requestFingerprint,
                        RangeAuthorizationIntentStatus.GRANTED));
            }
            return grant;
        } catch (RuntimeException e) {
            if (rangeIntentStore != null
                    && (existingIntent == null
                        || existingIntent.getStatus() != RangeAuthorizationIntentStatus.GRANTED)) {
                // 第 5 步：异常后不能判断 DB 是否已提交，标记 UNCERTAIN。
                // 重启或重试只能使用原 rangeId，禁止生成新 rangeId 扩大跳号。
                rangeIntentStore.save(new RangeAuthorizationIntent(rangeId, sceneId,
                        slotId, size, owner, requestFingerprint,
                        RangeAuthorizationIntentStatus.UNCERTAIN));
            }
            throw e;
        }
    }

    /**
     * 安装 DB 已授权的大区间到 Redis。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>从 DB 读取 range 授权，确认它属于指定的 scene + slot；</li>
     *   <li>构造 CAS 安装命令，Redis 校验 epoch、route_version、旧 range
     *       和旧末端；</li>
     *   <li>Redis 安装成功后，再把 DB 状态推进为 INSTALLED。</li>
     * </ol>
     *
     * <p>首次安装与耗尽替换必须使用不同条件。首次安装要求 Redis 没有旧状态；
     * 耗尽替换要求旧 rangeId、旧 end 与调用方预期完全一致，防止旧实例覆盖
     * 新状态或把未耗尽区间替换掉。</p>
     */
    public Segment installRange(String sceneId, int slotId, String rangeId,
                                long routeVersion, Long expectedEpoch,
                                String expectedOldRangeId, Long expectedOldEnd) {
        // 第 1 步：先查 DB 授权。Redis 不能安装未持久化的区间。
        RangeGrant grant = authority.getRangeGrant(rangeId);
        if (!grant.getSceneId().equals(sceneId) || grant.getSlotId() != slotId) {
            throw new AegisIdException("range does not belong to slot: " + rangeId);
        }
        // 第 2 步：携带调用方认为的旧状态构造 CAS 命令。
        InstallSegmentCommand command = new InstallSegmentCommand(grant, routeVersion,
                expectedEpoch, expectedOldRangeId, expectedOldEnd);
        // 第 3 步：Redis 原子安装。任一身份或边界不匹配都会失败，不做覆盖。
        Segment segment = allocator.install(command);
        // 第 4 步：安装确认后推进 DB 状态。若这里失败，后续只能按 rangeId
        // 幂等恢复，不能换 ID 重新授权。
        authority.markRangeInstalled(rangeId);
        return segment;
    }

    /**
     * 恢复一次已经持久化但未确认结果的 alloc_id 申请。
     *
     * <p>进程重启后调用。NORMAL 模式先查询 Redis 是否已经记录该 alloc_id，
     * 未命中则携带完整身份重试原请求，禁止生成新的 alloc_id。</p>
     *
     * <p>DB_ONLY 模式完全不访问 Redis，只按本地意图中的 rangeId 恢复 DB 授权。
     * 若意图属于旧 epoch，则直接拒绝：旧代次授权可能已经被提升流程废弃，
     * 恢复它只会把已跳过的尾部重新解释为可发号区间。</p>
     */
    public Segment recoverAllocation(String sceneId, int slotId, String allocId) {
        // 第 1 步：恢复必须以“请求前已落盘”的意图为依据。
        AllocationIntent intent = intentStore.load(allocId);
        if (intent == null) {
            throw new AegisIdException("allocation intent not found: " + allocId);
        }
        // 第 2 步：校验意图完整身份，防止把 A 槽意图恢复到 B 槽。
        if (!intent.getAllocId().equals(allocId)
                || !intent.getSceneId().equals(sceneId)
                || intent.getSlotId() != slotId) {
            throw new AegisIdException("allocation intent does not match slot: " + allocId);
        }

        SlotState currentSlot = authority.getSlotState(sceneId, slotId);
        if (currentSlot.getRuntimeState() == SlotRuntimeState.DB_ONLY) {
            return recoverDbOnlyAllocation(intent, currentSlot);
        }
        if (currentSlot.getRuntimeState() != SlotRuntimeState.NORMAL) {
            throw new AegisIdException("slot is not recoverable: "
                    + currentSlot.getRuntimeState());
        }
        if (intent.getEpoch() != currentSlot.getEpoch()) {
            // DB_ONLY 之外的旧代次同样不能重放。这里提前失败，避免把旧意图
            // 安装到新路由，或让旧实例在 epoch 提升后继续扩大边界。
            throw new AegisIdException("allocation intent epoch is stale: allocId="
                    + allocId + ", intentEpoch=" + intent.getEpoch()
                    + ", currentEpoch=" + currentSlot.getEpoch());
        }

        // 第 3 步：如果 DB 显示授权尚未安装 Redis，先按原授权补一次安装。
        // 这一步用于恢复“DB 已授权但进程在安装前崩溃”的窗口。
        RangeGrant grant = authority.getRangeGrant(intent.getRangeId());
        if (grant.getStatus() == RangeGrantStatus.GRANTED) {
            installRange(sceneId, slotId, grant.getRangeId(),
                    authority.getSlotState(sceneId, slotId).getRouteVersion(),
                    grant.getEpoch(), null, null);
        }

        // 第 4 步：先查原 alloc_id 是否已经拆出。命中则不能再次推进 cursor。
        Segment segment = allocator.getAllocation(sceneId, slotId, allocId);
        if (segment == null) {
            try {
                // 第 5 步：Redis 没有该 alloc_id 时，才允许用同一 alloc_id 重试。
                // 指纹必须保持不变，否则 Redis 会拒绝 allocId conflict。
                segment = allocator.allocate(sceneId, slotId, intent.getEpoch(),
                        intent.getRangeId(), allocId, intent.getSize(),
                        requestFingerprint(allocId, intent.getConsumer()));
            } catch (AegisIdException e) {
                intentStore.save(intent.withStatus(AllocationIntentStatus.UNCERTAIN));
                throw e;
            }
        }
        // 第 6 步：确认结果后更新本地意图与 DB 观测，供对账和审计使用。
        intentStore.save(intent.withStatus(AllocationIntentStatus.ALLOCATED));
        authority.recordAllocation(new AllocObservation(allocId, sceneId, slotId,
                segment.getEpoch(), segment.getRangeId(), segment.getStart(),
                segment.getEnd(), intent.getConsumer(),
                requestFingerprint(allocId, intent.getConsumer()), AllocStatus.OBSERVED));
        authority.markRangeConsuming(segment.getRangeId());
        return segment;
    }

    /**
     * 启动时恢复所有 REQUESTED / UNCERTAIN 的小批领取意图。
     *
     * <p>恢复结果只用于确认 Redis 原结果、记录观测和推进状态；不会重新安装到
     * 本地缓冲。JVM 崩溃后无法证明原消费位置，因此恢复出的旧批次按永久跳号处理。</p>
     */
    public synchronized List<Segment> recoverPendingAllocations() {
        List<Segment> recovered = new ArrayList<Segment>();
        // 只恢复 REQUESTED / UNCERTAIN。ALLOCATED 表示上次已经确认，不需要重放。
        for (AllocationIntent intent : intentStore.loadAll()) {
            if (intent.getStatus() != AllocationIntentStatus.REQUESTED
                    && intent.getStatus() != AllocationIntentStatus.UNCERTAIN) {
                continue;
            }
            recovered.add(recoverAllocation(intent.getSceneId(), intent.getSlotId(),
                    intent.getAllocId()));
        }
        return recovered;
    }

    @Override
    public AllocObservation allocate(String sceneId, int slotId, String allocId,
                                      int size, String consumer) {
        SlotState slot = authority.getSlotState(sceneId, slotId);
        if (slot.getRuntimeState() == SlotRuntimeState.DB_ONLY) {
            return allocateDbOnlyExplicit(sceneId, slotId, allocId, size, consumer, slot);
        }
        if (slot.getRuntimeState() != SlotRuntimeState.NORMAL) {
            throw new AegisIdException("slot is not allocatable: " + slot.getRuntimeState());
        }
        RangeGrant grant = activeGrant(sceneId, slotId, slot.getEpoch());
        if (grant.getStatus() == RangeGrantStatus.GRANTED) {
            installRange(sceneId, slotId, grant.getRangeId(), slot.getRouteVersion(),
                    slot.getEpoch(), null, null);
            grant = authority.getRangeGrant(grant.getRangeId());
        }
        String fingerprint = allocId + ":" + consumer;
        intentStore.save(new AllocationIntent(allocId, sceneId, slotId, slot.getEpoch(),
                grant.getRangeId(), size, consumer, AllocationIntentStatus.REQUESTED));
        Segment segment = allocator.allocate(sceneId, slotId, slot.getEpoch(),
                grant.getRangeId(), allocId, size, fingerprint);
        intentStore.save(intentStore.load(allocId).withStatus(AllocationIntentStatus.ALLOCATED));
        AllocObservation observation = new AllocObservation(allocId, sceneId, slotId,
                slot.getEpoch(), grant.getRangeId(), segment.getStart(), segment.getEnd(),
                consumer, fingerprint, AllocStatus.OBSERVED);
        authority.recordAllocation(observation);
        authority.markRangeConsuming(grant.getRangeId());
        return observation;
    }

    @Override
    public synchronized long nextId(String sceneId, int slotId) {
        // 第 1 步：读取权威契约和槽状态。这里当前实现仍查 DB，是为了让基线
        // 服务保持简单；生产 SDK 可将 ACTIVE/NORMAL 缓存在进程内，并在补段时
        // 由 Redis/服务端校验 epoch。
        Scene scene = authority.getScene(sceneId);
        SlotState slot = authority.getSlotState(sceneId, slotId);
        if (scene.getStatus() != SceneStatus.ACTIVE) {
            throw new AegisIdException("scene is not active: " + sceneId);
        }
        if (slot.getRuntimeState() != SlotRuntimeState.NORMAL
                && slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
            throw new AegisIdException("slot is not allocatable: " + slot.getRuntimeState());
        }

        LocalBuffer buffer = buffer(sceneId, slotId);
        // 第 2 步：当前号段耗尽时优先提升预取好的 next，避免同步等 Redis。
        if (buffer.current == null || buffer.cursor >= buffer.current.getEnd()) {
            if (buffer.next != null) {
                buffer.promoteNext();
            } else {
                // 没有预取成功时才同步补段。这是唯一可能阻塞发号的路径。
                buffer.current = allocateLocalSegment(sceneId, slotId);
                buffer.cursor = buffer.current.getStart();
            }
        }
        // 第 3 步：先取 cursor 再推进。即使后续预取失败，当前号段仍可继续发。
        long sequence = buffer.cursor;
        buffer.cursor++;
        // 第 4 步：槽内序列编码为最终 64 位正数。
        long id = scene.getLayout().encode(slotId, sequence);
        // 第 5 步：当前号段剩余不足一半时准备 next，形成双缓冲。
        prefetchIfNecessary(buffer, sceneId, slotId);
        return id;
    }

    @Override
    public void freezeSlot(String sceneId, int slotId) {
        authority.freezeSlot(sceneId, slotId);
    }

    @Override
    public void resumeSlot(String sceneId, int slotId) {
        authority.resumeSlot(sceneId, slotId);
    }

    /**
     * 从 DB_ONLY 受控恢复 NORMAL。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>由 DB 权威层校验 expectedEpoch / expectedRouteVersion；</li>
     *   <li>废弃当前 DB_ONLY 代次的活跃小批授权，未消费尾部永久跳号；</li>
     *   <li>发布新的 routeVersion 与 ACTIVE Redis 路由；</li>
     *   <li>槽状态回到 NORMAL，后续授权从 authorizedEnd 之后开始。</li>
     * </ol>
     */
    @Override
    public SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                                          long expectedEpoch,
                                          long expectedRouteVersion,
                                          String newRedisBucket,
                                          String operator, String reason) {
        return authority.resumeSlotFromDbOnly(sceneId, slotId, expectedEpoch,
                expectedRouteVersion, newRedisBucket, operator, reason);
    }

    /**
     * 控制面专用：提升代次并切换 DB_ONLY。
     *
     * <p>Layered 服务只负责把动作交给 DB 权威层，不在 JVM 内自行修改 epoch。
     * 调用前必须已经冻结或隔离旧 Redis 入口；否则即使 DB epoch 已提升，
     * 旧入口仍可能继续发号，破坏 fencing 语义。</p>
     */
    @Override
    public SlotState promoteEpochToDbOnly(String sceneId, int slotId, long expectedEpoch,
                                          long safeAuthorizedEnd, String operator,
                                          String reason) {
        return authority.promoteEpochToDbOnly(sceneId, slotId, expectedEpoch,
                safeAuthorizedEnd, operator, reason);
    }

    @Override
    public void closeScene(String sceneId) {
        authority.closeScene(sceneId);
    }

    @Override
    public Scene getScene(String sceneId) {
        return authority.getScene(sceneId);
    }

    @Override
    public List<Scene> listScenes(SceneQuery query) {
        return authority.listScenes(query);
    }

    @Override
    public List<SlotState> listSlots(String sceneId) {
        return authority.listSlots(sceneId);
    }

    @Override
    public SlotState getSlotState(String sceneId, int slotId) {
        return authority.getSlotState(sceneId, slotId);
    }

    @Override
    public RangeGrant getRangeGrant(String rangeId) {
        return authority.getRangeGrant(rangeId);
    }

    @Override
    public AllocObservation getAllocObservation(String allocId) {
        return authority.getAllocObservation(allocId);
    }

    @Override
    public List<RangeGrant> listRangeGrants(String sceneId) {
        return authority.listRangeGrants(sceneId);
    }

    @Override
    public List<AllocObservation> listAllocObservations(String sceneId) {
        return authority.listAllocObservations(sceneId);
    }

    private Segment allocateLocalSegment(String sceneId, int slotId) {
        LocalBuffer buffer = buffer(sceneId, slotId);
        // 第 1 步：同槽只能有一个未确认申请。超时后必须复用原 alloc_id，
        // 否则可能出现两个小批，且其中一个无法解释。
        if (buffer.pendingIntent != null) {
            return retryPendingAllocation(buffer);
        }

        // 第 2 步：读取当前权威槽状态，锁定本次申请使用的 epoch 和 route。
        SlotState slot = authority.getSlotState(sceneId, slotId);
        if (slot.getRuntimeState() == SlotRuntimeState.DB_ONLY) {
            // DB_ONLY 是受控降级路径：禁止安装 Redis，也禁止把小批交给
            // Redis cursor 拆段。这里直接向 DB 申请一个独立小授权。
            return allocateDbOnlyLocalSegment(sceneId, slotId, buffer, slot);
        }
        if (slot.getRuntimeState() != SlotRuntimeState.NORMAL) {
            throw new AegisIdException("slot is not allocatable: " + slot.getRuntimeState());
        }
        RangeGrant grant = activeGrant(sceneId, slotId, slot.getEpoch());
        // 第 3 步：授权尚未安装 Redis 时先安装。Redis 只能使用 DB 授权红线。
        if (grant.getStatus() == RangeGrantStatus.GRANTED) {
            installRange(sceneId, slotId, grant.getRangeId(), slot.getRouteVersion(),
                    slot.getEpoch(), null, null);
            grant = authority.getRangeGrant(grant.getRangeId());
        }
        // 第 4 步：生成 alloc_id 并计算稳定指纹。指纹用于区分同一 alloc_id
        // 的原请求和错误复用。
        String allocId = UUID.randomUUID().toString();
        String fingerprint = requestFingerprint(allocId, consumer);
        AllocationIntent intent = new AllocationIntent(allocId, sceneId, slotId,
                slot.getEpoch(), grant.getRangeId(), allocBatchSize, consumer,
                AllocationIntentStatus.REQUESTED);
        // 第 5 步：请求 Redis 前必须先落盘。若这一步失败，可以安全生成新申请。
        intentStore.save(intent);
        Segment segment;
        try {
            // 第 6 步：Redis Lua 原子执行 alloc_id 幂等检查、边界检查和 cursor 推进。
            segment = allocator.allocate(sceneId, slotId, slot.getEpoch(),
                    grant.getRangeId(), allocId, allocBatchSize, fingerprint);
        } catch (AegisIdException e) {
            // 第 7 步：异常不等于失败。请求可能已写成功但响应丢失，
            // 因此状态只能是 UNCERTAIN，不能删除或生成新 alloc_id。
            buffer.pendingIntent = intent.withStatus(AllocationIntentStatus.UNCERTAIN);
            intentStore.save(buffer.pendingIntent);
            throw e;
        }
        // 第 8 步：确认成功后记录 ALLOCATED 与 DB 观测，供审计和对账。
        intentStore.save(intent.withStatus(AllocationIntentStatus.ALLOCATED));
        authority.recordAllocation(new AllocObservation(allocId, sceneId, slotId,
                slot.getEpoch(), grant.getRangeId(), segment.getStart(), segment.getEnd(),
                consumer, fingerprint, AllocStatus.OBSERVED));
        authority.markRangeConsuming(grant.getRangeId());
        return segment;
    }

    private Segment retryPendingAllocation(LocalBuffer buffer) {
        AllocationIntent intent = buffer.pendingIntent;
        SlotState slot = authority.getSlotState(intent.getSceneId(), intent.getSlotId());
        if (slot.getRuntimeState() == SlotRuntimeState.DB_ONLY) {
            // Redis 异常导致 pending 后，控制面把槽切到 DB_ONLY：
            // 原 allocId 仍要恢复，但必须走 DB 意图，不能重试 Redis。
            Segment segment = recoverDbOnlyAllocation(intent, slot);
            buffer.pendingIntent = null;
            return segment;
        }
        Segment segment;
        try {
            // Redis 脚本本身支持 alloc_id 幂等：已存在则返回原区间，
            // 不存在则按当前 cursor 推进。这里仍必须传原完整身份。
            segment = allocator.allocate(intent.getSceneId(), intent.getSlotId(),
                    intent.getEpoch(), intent.getRangeId(), intent.getAllocId(),
                    intent.getSize(), requestFingerprint(intent.getAllocId(),
                            intent.getConsumer()));
        } catch (AegisIdException e) {
            intentStore.save(intent.withStatus(AllocationIntentStatus.UNCERTAIN));
            throw e;
        }
        buffer.pendingIntent = null;
        intentStore.save(intent.withStatus(AllocationIntentStatus.ALLOCATED));
        authority.recordAllocation(new AllocObservation(intent.getAllocId(),
                intent.getSceneId(), intent.getSlotId(), intent.getEpoch(),
                intent.getRangeId(), segment.getStart(), segment.getEnd(),
                intent.getConsumer(), requestFingerprint(intent.getAllocId(),
                intent.getConsumer()), AllocStatus.OBSERVED));
        authority.markRangeConsuming(intent.getRangeId());
        return segment;
    }

    private static String requestFingerprint(String allocId, String consumer) {
        return allocId + ":" + consumer;
    }

    /**
     * DB_ONLY 显式领取路径（外部调用方指定 allocId）。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>查询本地 allocId 意图，已存在则只允许同身份恢复；</li>
     *   <li>不存在时生成与 allocId 绑定的 rangeId；</li>
     *   <li>先落盘 REQUESTED，再调用 DB authorize；</li>
     *   <li>授权成功后推进 range 为 CONSUMING 并写入 alloc 观测；</li>
     *   <li>任何异常把 allocId 标记 UNCERTAIN，禁止换 ID 重试。</li>
     * </ol>
     *
     * <p>DB_ONLY 的每个小批在 DB 中都有独立 range 授权，因此它适合短时兜底，
     * 不适合长期高吞吐；长期高吞吐必须恢复 NORMAL 或切换其他受控链路。</p>
     */
    private AllocObservation allocateDbOnlyExplicit(String sceneId, int slotId,
                                                     String allocId, int size,
                                                     String consumer, SlotState slot) {
        AllocationIntent existing = intentStore.load(allocId);
        if (existing != null) {
            if (!existing.getSceneId().equals(sceneId)
                    || existing.getSlotId() != slotId
                    || existing.getSize() != size
                    || !existing.getConsumer().equals(consumer)) {
                throw new AegisIdException("allocation intent conflict: " + allocId);
            }
            Segment segment = recoverDbOnlyAllocation(existing, slot);
            return authority.getAllocObservation(allocId);
        }

        String rangeId = dbOnlyRangeId(allocId);
        AllocationIntent intent = new AllocationIntent(allocId, sceneId, slotId,
                slot.getEpoch(), rangeId, size, consumer,
                AllocationIntentStatus.REQUESTED);
        intentStore.save(intent);
        try {
            RangeGrant grant = authorize(sceneId, slotId, rangeId, size,
                    slot.getOwner(), requestFingerprint(allocId, consumer));
            authority.markRangeConsuming(grant.getRangeId());
            AllocObservation observation = new AllocObservation(allocId, sceneId,
                    slotId, grant.getEpoch(), grant.getRangeId(), grant.getStart(),
                    grant.getEnd(), consumer, requestFingerprint(allocId, consumer),
                    AllocStatus.OBSERVED);
            authority.recordAllocation(observation);
            intentStore.save(intent.withStatus(AllocationIntentStatus.ALLOCATED));
            return observation;
        } catch (RuntimeException e) {
            intentStore.save(intent.withStatus(AllocationIntentStatus.UNCERTAIN));
            throw e;
        }
    }

    /**
     * DB_ONLY 本地补段路径（nextId 内部触发）。
     *
     * <p>与显式路径的唯一差异是 allocId/rangeId 由 JVM 生成。这里同样必须
     * 在调用 DB 前先保存 REQUESTED；进程崩溃后可用原 allocId 恢复该 DB 授权，
     * 未确认时不能生成新的 allocId 继续补段。</p>
     */
    private Segment allocateDbOnlyLocalSegment(String sceneId, int slotId,
                                                LocalBuffer buffer, SlotState slot) {
        String allocId = UUID.randomUUID().toString();
        String rangeId = dbOnlyRangeId(allocId);
        AllocationIntent intent = new AllocationIntent(allocId, sceneId, slotId,
                slot.getEpoch(), rangeId, allocBatchSize, consumer,
                AllocationIntentStatus.REQUESTED);
        buffer.pendingIntent = intent;
        intentStore.save(intent);
        try {
            RangeGrant grant = authorize(sceneId, slotId, rangeId, allocBatchSize,
                    slot.getOwner(), requestFingerprint(allocId, consumer));
            authority.markRangeConsuming(grant.getRangeId());
            AllocObservation observation = new AllocObservation(allocId, sceneId,
                    slotId, grant.getEpoch(), grant.getRangeId(), grant.getStart(),
                    grant.getEnd(), consumer, requestFingerprint(allocId, consumer),
                    AllocStatus.OBSERVED);
            authority.recordAllocation(observation);
            intentStore.save(intent.withStatus(AllocationIntentStatus.ALLOCATED));
            buffer.pendingIntent = null;
            return new Segment(sceneId, slotId, grant.getEpoch(), grant.getRangeId(),
                    allocId, grant.getStart(), grant.getEnd());
        } catch (RuntimeException e) {
            // authorize 或后置状态更新失败时，DB 可能已经提交。这里必须保留
            // pendingIntent，后续只能用同一 allocId 查询恢复。
            buffer.pendingIntent = intent.withStatus(AllocationIntentStatus.UNCERTAIN);
            intentStore.save(buffer.pendingIntent);
            throw e;
        }
    }

    /**
     * 恢复 DB_ONLY 的未确认小批授权。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验意图 epoch 与当前槽 epoch 完全一致；</li>
     *   <li>按原 rangeId 读取 DB 授权，并校验 scene/slot/epoch；</li>
     *   <li>GRANTED 表示授权已提交但状态未推进，可推进到 CONSUMING；</li>
     *   <li>CONSUMING 表示授权已在消费，可补写 alloc 观测；</li>
     *   <li>其他状态一律拒绝，进入人工恢复，不猜测是否可重放。</li>
     * </ol>
     */
    private Segment recoverDbOnlyAllocation(AllocationIntent intent, SlotState slot) {
        if (intent.getEpoch() != slot.getEpoch()) {
            // 旧代次意图只做审计，不允许在新代次中恢复。否则提升时废弃的
            // 尾部可能被重新发放，破坏“不确定区间永久跳号”的承诺。
            throw new AegisIdException("db-only allocation epoch is stale: allocId="
                    + intent.getAllocId() + ", intentEpoch=" + intent.getEpoch()
                    + ", currentEpoch=" + slot.getEpoch());
        }
        try {
            RangeGrant grant = authority.getRangeGrant(intent.getRangeId());
            if (!grant.getSceneId().equals(intent.getSceneId())
                    || grant.getSlotId() != intent.getSlotId()
                    || grant.getEpoch() != intent.getEpoch()) {
                throw new AegisIdException("db-only range does not match intent: "
                        + intent.getRangeId());
            }
            if (grant.getStatus() != RangeGrantStatus.GRANTED
                    && grant.getStatus() != RangeGrantStatus.CONSUMING) {
                throw new AegisIdException("db-only range is not recoverable: "
                        + intent.getRangeId() + ", status=" + grant.getStatus());
            }
            if (grant.getStatus() == RangeGrantStatus.GRANTED) {
                grant = authority.markRangeConsuming(grant.getRangeId());
            }
            if (authority.getAllocObservation(intent.getAllocId()) == null) {
                authority.recordAllocation(new AllocObservation(intent.getAllocId(),
                        intent.getSceneId(), intent.getSlotId(), grant.getEpoch(),
                        grant.getRangeId(), grant.getStart(), grant.getEnd(),
                        intent.getConsumer(), requestFingerprint(intent.getAllocId(),
                        intent.getConsumer()), AllocStatus.OBSERVED));
            }
            intentStore.save(intent.withStatus(AllocationIntentStatus.ALLOCATED));
            return new Segment(intent.getSceneId(), intent.getSlotId(), grant.getEpoch(),
                    grant.getRangeId(), intent.getAllocId(), grant.getStart(),
                    grant.getEnd());
        } catch (RuntimeException e) {
            intentStore.save(intent.withStatus(AllocationIntentStatus.UNCERTAIN));
            throw e;
        }
    }

    /** DB_ONLY 小批使用独立 range 授权，rangeId 由 allocId 派生，便于人工追踪。 */
    private static String dbOnlyRangeId(String allocId) {
        return "DBONLY-" + allocId;
    }

    private void prefetchIfNecessary(LocalBuffer buffer, String sceneId, int slotId) {
        // next 已经存在或 current 尚未建立时不重复预取。
        if (buffer.next != null || buffer.current == null) {
            return;
        }
        // 剩余超过当前小批一半时，认为还有足够时间等待下一次后台补段。
        long remaining = buffer.current.getEnd() - buffer.cursor;
        if (remaining > buffer.current.size() / 2L) {
            return;
        }
        try {
            buffer.next = allocateLocalSegment(sceneId, slotId);
        } catch (AegisIdException ignored) {
            // 当前号段仍有剩余时，预取失败不阻断本次本地发号；下次再尝试补段。
        }
    }

    private RangeGrant activeGrant(String sceneId, int slotId, long epoch) {
        List<RangeGrant> candidates = new ArrayList<RangeGrant>();
        // 只选择当前 epoch 下仍可安装或消费的授权，拒绝旧代次。
        for (RangeGrant grant : authority.listRangeGrants(sceneId)) {
            if (grant.getSlotId() == slotId && grant.getEpoch() == epoch
                    && (grant.getStatus() == RangeGrantStatus.GRANTED
                    || grant.getStatus() == RangeGrantStatus.INSTALLED
                    || grant.getStatus() == RangeGrantStatus.CONSUMING)) {
                candidates.add(grant);
            }
        }
        if (candidates.isEmpty()) {
            throw new AegisIdException("no active range grant for slot: "
                    + sceneId + "#" + slotId);
        }
        // 当前基线允许多个授权共存，但一次只安装末端最大的授权。
        // 真正的生产控制面应按状态机返回唯一 active range，避免依赖列表排序。
        RangeGrant selected = candidates.get(0);
        for (RangeGrant grant : candidates) {
            if (grant.getEnd() > selected.getEnd()) {
                selected = grant;
            }
        }
        return selected;
    }

    private LocalBuffer buffer(String sceneId, int slotId) {
        String key = sceneId + "#" + slotId;
        LocalBuffer buffer = buffers.get(key);
        if (buffer == null) {
            buffer = new LocalBuffer();
            buffers.put(key, buffer);
        }
        return buffer;
    }

    private static final class LocalBuffer {
        /** JVM 当前正在消费的小批，范围 [start, end)。 */
        private Segment current;

        /** current 中下一个待返回的槽内序列；只用于本地消费，不回写 DB。 */
        private long cursor;

        /** 已预取但尚未切换的下一小批，用于屏蔽 Redis 抖动。 */
        private Segment next;

        /**
         * 同槽未确认的小批申请。
         *
         * <p>非空表示上一次 allocate 抛出了异常，结果可能成功也可能失败。
         * 后续补段只能重试这个 alloc_id，直到确认结果或进入人工恢复。</p>
         */
        private AllocationIntent pendingIntent;

        private void promoteNext() {
            // 只有 current 耗尽时才允许切换，未用完的 current 不允许丢弃。
            current = next;
            cursor = current.getStart();
            next = null;
        }
    }
}
