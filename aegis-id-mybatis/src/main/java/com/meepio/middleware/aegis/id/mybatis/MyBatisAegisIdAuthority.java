package com.meepio.middleware.aegis.id.mybatis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.mybatis.entity.AllocObservationEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.ControlOperationEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.RangeGrantEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.RouteEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.SceneEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.SlotStateEntity;
import com.meepio.middleware.aegis.id.mybatis.entity.StrictSequenceEntity;
import com.meepio.middleware.aegis.id.mybatis.mapper.AllocObservationMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.ControlOperationMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.RangeGrantMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.RouteMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.SceneMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.SlotStateMapper;
import com.meepio.middleware.aegis.id.mybatis.mapper.StrictSequenceMapper;
import org.apache.ibatis.session.Configuration;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * 基于 MyBatis 的 DB 权威实现。
 *
 * <p>该类只负责场景契约、槽状态、授权边界、状态机和审计，不参与 Redis 拆段，
 * 也不参与 JVM 本地发号。所有会改变权威前沿或状态机的操作都包裹在
 * {@link TransactionTemplate} 中，保证以下不变量：</p>
 *
 * <ul>
 *   <li>授权记录插入与槽 {@code authorized_end} 推进原子提交；</li>
 *   <li>同一 {@code range_id} 重试返回同一授权，不推进第二次；</li>
 *   <li>条件更新检查 epoch、routeVersion、旧边界或乐观锁版本；</li>
 *   <li>控制操作与审计记录同事务提交。</li>
 * </ul>
 *
 * <p>MyBatis 层不承担 Redis 主从切换语义。若 Redis 状态可能回退，
 * 必须先冻结槽并走故障恢复流程，而不是继续从 DB 授权新号段。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * 1. createScene：校验并冻结 mode / layout / initialLocalSeq
 * 2. createSlot：创建槽状态，发布 ACTIVE 路由
 * 3. authorize：  在同一事务内幂等写入 range_id，并条件推进 authorized_end
 * 4. install：    Redis 只安装 DB 已 GRANTED 的授权，不扩大边界
 * 5. allocate：   Redis 只能在授权边界内为 JVM 拆小批
 * 6. observe：    recordAllocation 只记录观测值，不作为正确性依据
 * 7. control：    冻结 / 恢复时条件更新槽状态，并同事务写控制审计
 * </pre>
 */
public final class MyBatisAegisIdAuthority implements AegisIdAuthority {
    /**
     * MyBatis 会话模板。
     *
     * <p>必须与 {@link #transactionTemplate} 使用同一个 DataSource。这里的
     * SQL 执行都在 Spring 事务内发生；如果两者连接池不一致，行锁和事务提交
     * 就会失效，可能出现“授权记录已插入但槽前沿未推进”这类被拆开的中间状态。</p>
     */
    private final SqlSessionTemplate sqlSessionTemplate;

    /**
     * Spring 事务模板。
     *
     * <p>负责把“读权威状态 → 校验 fencing 条件 → 写授权/状态 → 写审计”
     * 封装成一个原子提交单元。任何条件更新影响行数不为 1 时都抛出异常回滚，
     * 禁止用重试覆盖并发方的结果。</p>
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * 创建 MyBatis 权威仓储。
     *
     * @param sqlSessionTemplate Spring 管理的 MyBatis 会话模板，必须与事务管理器使用同一 DataSource
     * @param transactionTemplate Spring 事务模板，负责授权与状态更新的原子性
     */
    public MyBatisAegisIdAuthority(SqlSessionTemplate sqlSessionTemplate,
                                   TransactionTemplate transactionTemplate) {
        if (sqlSessionTemplate == null) {
            throw new AegisIdException("sqlSessionTemplate must not be null");
        }
        if (transactionTemplate == null) {
            throw new AegisIdException("transactionTemplate must not be null");
        }
        this.sqlSessionTemplate = sqlSessionTemplate;
        this.transactionTemplate = transactionTemplate;
        registerMappers(sqlSessionTemplate.getConfiguration());
    }

    /**
     * 将本模块的 Mapper 注册到当前 MyBatis Configuration。
     *
     * <p>应用可以继续使用 @MapperScan 扫描这些接口；这里做幂等注册是为了让
     * 未扫描 {@code com.meepio.middleware.aegis.id.mybatis.mapper} 包的应用也能直接
     * 构造 authority，避免装配结果取决于隐式包扫描配置。</p>
     */
    private static void registerMappers(Configuration configuration) {
        registerMapper(configuration, SceneMapper.class);
        registerMapper(configuration, SlotStateMapper.class);
        registerMapper(configuration, RouteMapper.class);
        registerMapper(configuration, RangeGrantMapper.class);
        registerMapper(configuration, AllocObservationMapper.class);
        registerMapper(configuration, ControlOperationMapper.class);
        registerMapper(configuration, StrictSequenceMapper.class);
    }

    private static void registerMapper(Configuration configuration, Class<?> mapperType) {
        if (!configuration.hasMapper(mapperType)) {
            configuration.addMapper(mapperType);
        }
    }

    /**
     * 创建场景。模式与 ID 规则在这里冻结，创建后不允许修改。
     */
    @Override
    public Scene createScene(final String sceneId, final IdMode mode, final IdLayout layout,
                             final long initialLocalSeq, final String ownerApp) {
        validateSceneInput(sceneId, mode, layout, initialLocalSeq);
        return transactionTemplate.execute(new TransactionCallback<Scene>() {
            @Override
            public Scene doInTransaction(TransactionStatus status) {
                // Step 1：先在事务内确认场景不存在，防止并发重复创建。
                if (sceneMapper().selectBySceneId(sceneId) != null) {
                    throw new AegisIdException("scene already exists: " + sceneId);
                }

                // Step 2：冻结场景契约。mode 和 layout 后续不可修改，
                // initialLocalSeq 是所有槽的初始排他边界。
                SceneEntity entity = new SceneEntity();
                Date now = now();
                entity.setSceneId(sceneId);
                entity.setMode(mode.name());
                entity.setIdLayoutVersion(layout.name());
                entity.setInitialLocalSeq(initialLocalSeq);
                entity.setSceneStatus(SceneStatus.ACTIVE.name());
                entity.setOwnerApp(ownerApp);
                entity.setCreatedAt(now);
                entity.setUpdatedAt(now);

                // Step 3：插入场景并回读数据库默认值 / 时间戳，返回持久化后的契约。
                sceneMapper().insert(entity);

                // Step 4：严格连号场景需要同步初始化独立串行序列行。
                // 该行不参与通用 slot 授权，只服务 STRICT_CONTIGUOUS 的事务绑定发号。
                if (mode == IdMode.STRICT_CONTIGUOUS) {
                    StrictSequenceEntity sequence = new StrictSequenceEntity();
                    sequence.setSceneId(sceneId);
                    sequence.setCurrentSeq(initialLocalSeq);
                    sequence.setMaxSeq(layout.maxSequence());
                    sequence.setStatus("ACTIVE");
                    sequence.setCreatedAt(now);
                    sequence.setUpdatedAt(now);
                    strictSequenceMapper().insert(sequence);
                }
                return toScene(sceneMapper().selectBySceneId(sceneId));
            }
        });
    }

    /**
     * 创建逻辑槽并发布初始路由。
     *
     * <p>槽内 {@code authorized_end} 初始为场景的 {@code initialLocalSeq}。
     * 该值是排他边界，也表示“已经预占到此处”的权威前沿。</p>
     */
    @Override
    public SlotState createSlot(final String sceneId, final int slotId, final long epoch,
                                final long routeVersion, final String owner) {
        return transactionTemplate.execute(new TransactionCallback<SlotState>() {
            @Override
            public SlotState doInTransaction(TransactionStatus status) {
                // Step 1：锁住场景，防止与 closeScene 等控制面操作并发交错。
                Scene scene = lockScene(sceneId);
                requireUniqueTrendScene(scene, "createSlot");
                if (scene.getStatus() != SceneStatus.ACTIVE) {
                    throw new AegisIdException("scene is not active: " + sceneId);
                }
                validateSlotInput(scene, slotId, epoch, routeVersion, owner);

                // Step 2：同一 scene + slot 只能创建一次；重试创建走幂等查询，
                // 不能创建出第二个同编号槽。
                if (slotStateMapper().selectBySceneAndSlot(sceneId, slotId) != null) {
                    throw new AegisIdException("slot already exists: " + sceneId + "#" + slotId);
                }

                // Step 3：初始化权威槽状态。authorizedEnd 使用场景的
                // initialLocalSeq，含义是 [0, authorizedEnd) 已被视为预占，
                // 后续授权只能从该排他边界开始。
                Date now = now();
                SlotStateEntity slot = new SlotStateEntity();
                slot.setSceneId(sceneId);
                slot.setSlotId(slotId);
                slot.setEpoch(epoch);
                slot.setRouteVersion(routeVersion);
                slot.setAuthorizedEnd(scene.getInitialLocalSeq());
                slot.setRuntimeState(SlotRuntimeState.NORMAL.name());
                slot.setOwner(owner);
                slot.setVersion(1L);
                slot.setUpdatedAt(now);
                slotStateMapper().insert(slot);

                // Step 4：发布初始 Redis 路由。路由版本与 epoch 一并落库，
                // 使 Redis 安装和 JVM 领段都有可校验的控制面身份。
                RouteEntity route = new RouteEntity();
                route.setSceneId(sceneId);
                route.setSlotId(slotId);
                route.setRouteVersion(routeVersion);
                route.setEpoch(epoch);
                route.setRedisBucket(defaultBucket(sceneId, slotId));
                route.setStatus("ACTIVE");
                route.setPublishedAt(now);
                routeMapper().insert(route);

                // Step 5：回读槽状态，把数据库生成的完整状态返回给调用方。
                return toSlot(slotStateMapper().selectBySceneAndSlot(sceneId, slotId));
            }
        });
    }

    /**
     * 幂等授权一个大区间。
     *
     * <p>同一 {@code range_id} 的重试必须携带同一 scene/slot/owner/fingerprint；
     * 命中已有授权时直接返回旧结果，不再推进槽前沿。新授权从当前
     * {@code authorized_end} 开始，写入授权记录后用条件更新推进边界。</p>
     *
     * <p>如果条件更新影响行数不是 1，说明并发方已经改变槽状态，当前事务必须回滚。
     * 不能在异常后换一个 range_id 重试；调用方只能用同一个 range_id 查询原结果。</p>
     */
    @Override
    public RangeGrant authorize(final String sceneId, final int slotId, final String rangeId,
                                final long size, final String owner,
                                final String requestFingerprint) {
        if (rangeId == null || rangeId.trim().isEmpty()) {
            throw new AegisIdException("rangeId must not be empty");
        }
        if (requestFingerprint == null || requestFingerprint.trim().isEmpty()) {
            throw new AegisIdException("requestFingerprint must not be empty");
        }
        if (size <= 0) {
            throw new AegisIdException("size must be positive: " + size);
        }
        return transactionTemplate.execute(new TransactionCallback<RangeGrant>() {
            @Override
            public RangeGrant doInTransaction(TransactionStatus status) {
                // Step 1：锁定场景与槽。场景锁用于阻止关闭/控制操作并发修改；
                // 槽锁串行化同一槽的授权边界推进。
                Scene scene = lockScene(sceneId);
                requireUniqueTrendScene(scene, "authorize");
                SlotState slot = lockSlot(sceneId, slotId);
                if (scene.getStatus() != SceneStatus.ACTIVE) {
                    throw new AegisIdException("scene is not active: " + sceneId);
                }
                if (slot.getRuntimeState() != SlotRuntimeState.NORMAL
                        && slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
                    throw new AegisIdException("slot is not authorizable: "
                            + slot.getRuntimeState());
                }

                // Step 2：先按 range_id 查询历史授权。所有超时重试必须复用
                // 同一个 range_id；命中后校验身份和指纹，完全一致则返回旧结果。
                RangeGrantEntity existing = rangeGrantMapper().selectByRangeId(rangeId);
                if (existing != null) {
                    // Step 2a：rangeId 只能在当前代次内幂等重放。epoch 已提升时，
                    // 旧授权必须拒绝，调用方只能按故障流程查看审计结果。
                    if (existing.getEpoch() != slot.getEpoch()) {
                        throw new AegisIdException("stale epoch for rangeId: " + rangeId
                                + ", expected slot epoch=" + slot.getEpoch()
                                + ", range epoch=" + existing.getEpoch());
                    }
                    if (!sameAuthorization(existing, sceneId, slotId, size, owner,
                            requestFingerprint)) {
                        throw new AegisIdException("rangeId conflict: " + rangeId);
                    }
                    return toRangeGrant(existing);
                }

                // Step 3：新授权从当前权威排他边界 authorized_end 开始。
                // end 必须仍在 slot sequence 的容量内；溢出或越界立即失败，
                // 不允许回绕，也不允许用新 epoch 免费重用旧 ID 空间。
                long start = slot.getAuthorizedEnd();
                long end = start + size;
                if (end < start || end > scene.getLayout().maxSequence()) {
                    throw new AegisIdException("authorized range exceeds sequence capacity");
                }

                // Step 4：先写授权记录。range_id 唯一，请求指纹用于识别
                // “同一逻辑授权”的重复提交；此时记录仍只是 GRANTED。
                Date now = now();
                RangeGrantEntity grant = new RangeGrantEntity();
                grant.setRangeId(rangeId);
                grant.setSceneId(sceneId);
                grant.setSlotId(slotId);
                grant.setEpoch(slot.getEpoch());
                grant.setStart(start);
                grant.setEnd(end);
                grant.setOwner(owner);
                grant.setStatus(RangeGrantStatus.GRANTED.name());
                grant.setRequestFingerprint(requestFingerprint);
                grant.setCreatedAt(now);
                grant.setUpdatedAt(now);
                rangeGrantMapper().insert(grant);

                // Step 5：条件推进槽的 authorized_end。WHERE 同时校验
                // epoch、routeVersion、旧 authorized_end 和乐观锁 version。
                // 影响行数不是 1 表示槽状态已被并发方改变，当前事务必须回滚。
                int updated = slotStateMapper().updateAuthorizedEnd(
                        sceneId, slotId, slot.getEpoch(), slot.getRouteVersion(),
                        start, end, slot.getVersion(), now);
                if (updated != 1) {
                    throw new AegisIdException("slot state changed during authorization");
                }

                // Step 6：回读持久化结果。授权成功后 [start,end) 均视为预占，
                // 即使 Redis/JVM 后续未消费，尾部也不回收。
                return toRangeGrant(rangeGrantMapper().selectByRangeId(rangeId));
            }
        });
    }

    /** 标记授权已安装到 Redis。只有 GRANTED 授权可以进入该状态。 */
    @Override
    public RangeGrant markRangeInstalled(String rangeId) {
        return transitionRange(rangeId, RangeGrantStatus.INSTALLED);
    }

    /** 标记授权进入消费状态。安装成功且开始拆段后使用。 */
    @Override
    public RangeGrant markRangeConsuming(String rangeId) {
        return transitionRange(rangeId, RangeGrantStatus.CONSUMING);
    }

    /** 关闭授权。终态记录只用于审计，不代表未消费尾号可以回收。 */
    @Override
    public RangeGrant markRangeClosed(String rangeId) {
        return transitionRange(rangeId, RangeGrantStatus.CLOSED);
    }

    /**
     * 记录 Redis 拆段观测数据。
     *
     * <p>同 {@code alloc_id} 重放时，区间和身份必须完全一致；状态可以更新，
     * 但区间不允许变化。该记录是观测值，不是 Redis 游标的权威来源。</p>
     */
    @Override
    public AllocObservation recordAllocation(final AllocObservation observation) {
        if (observation == null) {
            throw new AegisIdException("observation must not be null");
        }
        return transactionTemplate.execute(new TransactionCallback<AllocObservation>() {
            @Override
            public AllocObservation doInTransaction(TransactionStatus status) {
                AllocObservationMapper mapper = allocObservationMapper();
                // Step 1：按 alloc_id 先查历史记录，保证超时后的重复上报幂等。
                AllocObservationEntity existing = mapper.selectByAllocId(
                        observation.getAllocId());
                if (existing == null) {
                    // Step 2a：首次上报，完整保存区间、身份、指纹和观测状态。
                    mapper.insert(toAllocObservationEntity(observation, now()));
                } else {
                    // Step 2b：重放时区间和身份必须完全一致；只允许更新观测状态。
                    // 任何区间变化都说明 alloc_id 被复用或 Redis 状态回退，必须失败。
                    if (!sameObservation(toAllocObservation(existing), observation)) {
                        throw new AegisIdException("allocId conflict: "
                                + observation.getAllocId());
                    }
                    mapper.updateObservedStatus(observation.getAllocId(),
                            observation.getStatus().name(), now());
                }
                // Step 3：回读数据库记录，用于对账和故障盘点。
                return toAllocObservation(mapper.selectByAllocId(observation.getAllocId()));
            }
        });
    }

    /** 冻结槽：停止新授权与新拆段，已合法取出的本地存量可按预案消费。 */
    @Override
    public void freezeSlot(String sceneId, int slotId) {
        controlSlot(sceneId, slotId, SlotRuntimeState.FROZEN, "FREEZE");
    }

    /** 恢复槽。恢复只改变运行状态，不能修复或回退授权前沿。 */
    @Override
    public void resumeSlot(String sceneId, int slotId) {
        controlSlot(sceneId, slotId, SlotRuntimeState.NORMAL, "RESUME");
    }

    /**
     * 提升 epoch 并切换 DB_ONLY。
     *
     * <p>该操作只在控制面故障恢复时使用。执行前必须已经冻结或隔离旧 Redis
     * 入口；本方法只负责把 DB 权威状态推进到新代次，不能替代网络层面的
     * 旧连接拒绝或实例下线。</p>
     *
     * <p>核心流程：</p>
     * <ol>
     *   <li>锁定场景与槽，确认场景仍处于 ACTIVE；</li>
     *   <li>校验 expectedEpoch 与安全前沿，拒绝旧请求和边界回退；</li>
     *   <li>原子提升 epoch / routeVersion，推进 authorized_end 到安全前沿；</li>
     *   <li>关闭旧 route，并发布一条 CLOSED 的 DB_ONLY 路由版本记录；</li>
     *   <li>批量废弃旧代次未终态授权，未消费尾部永久跳过；</li>
     *   <li>写控制审计后提交，返回新代次槽状态。</li>
     * </ol>
     */
    @Override
    public SlotState promoteEpochToDbOnly(final String sceneId, final int slotId,
                                           final long expectedEpoch,
                                           final long safeAuthorizedEnd,
                                           final String operator, final String reason) {
        if (operator == null || operator.trim().isEmpty()) {
            throw new AegisIdException("operator must not be empty");
        }
        return transactionTemplate.execute(new TransactionCallback<SlotState>() {
            @Override
            public SlotState doInTransaction(TransactionStatus status) {
                // Step 1：锁住场景与槽。场景锁防止 closeScene 并发提交，
                // 槽锁串行化 epoch/routeVersion 的条件推进。
                Scene scene = lockScene(sceneId);
                requireUniqueTrendScene(scene, "promoteEpochToDbOnly");
                SlotState slot = lockSlot(sceneId, slotId);
                if (scene.getStatus() != SceneStatus.ACTIVE) {
                    throw new AegisIdException("scene is not active: " + sceneId);
                }

                // Step 2：只允许从 FROZEN / SUSPECT 进入故障代次切换。
                // NORMAL 表示旧入口尚未被隔离，DB_ONLY 表示该槽已经在更低代次切换。
                if (slot.getRuntimeState() != SlotRuntimeState.FROZEN
                        && slot.getRuntimeState() != SlotRuntimeState.SUSPECT) {
                    throw new AegisIdException("slot must be FROZEN or SUSPECT before promotion: "
                            + slot.getRuntimeState());
                }
                if (slot.getEpoch() != expectedEpoch) {
                    throw new AegisIdException("stale epoch: expected=" + expectedEpoch
                            + ", actual=" + slot.getEpoch());
                }

                // Step 3：安全前沿只能向前。safeAuthorizedEnd 必须覆盖所有
                // 已确认预占与无法确认但可能已返回的尾部；证明不了的部分
                // 通过永久跳号处理，不能尝试回收。
                if (safeAuthorizedEnd < slot.getAuthorizedEnd()) {
                    throw new AegisIdException("safe authorized end must not go backwards");
                }
                if (safeAuthorizedEnd > scene.getLayout().maxSequence()) {
                    throw new AegisIdException("safe authorized end exceeds sequence capacity");
                }

                Date now = now();
                long newEpoch = slot.getEpoch() + 1L;
                long newRouteVersion = slot.getRouteVersion() + 1L;

                // Step 4：核心 CAS。epoch、routeVersion、旧边界和乐观锁全部匹配
                // 才能提升。影响行数不是 1 表示并发方已修改，整个事务回滚。
                int updated = slotStateMapper().promoteEpochToDbOnly(
                        sceneId, slotId, slot.getEpoch(), newEpoch,
                        slot.getRouteVersion(), newRouteVersion,
                        slot.getAuthorizedEnd(), safeAuthorizedEnd,
                        SlotRuntimeState.DB_ONLY.name(), slot.getVersion(), now);
                if (updated != 1) {
                    throw new AegisIdException("slot state changed during epoch promotion");
                }

                // Step 5：关闭旧路由。这个状态是控制面 fencing 依据；
                // 真正阻止旧连接仍需代理、路由开关或实例下线。
                routeMapper().closeRoute(sceneId, slotId,
                        slot.getRouteVersion(), slot.getEpoch());

                // Step 6：写入新 routeVersion 的历史记录。状态为 CLOSED，
                // 表示当前是 DB_ONLY 代次，没有允许补段的 Redis 路由。
                RouteEntity dbOnlyRoute = new RouteEntity();
                dbOnlyRoute.setSceneId(sceneId);
                dbOnlyRoute.setSlotId(slotId);
                dbOnlyRoute.setRouteVersion(newRouteVersion);
                dbOnlyRoute.setEpoch(newEpoch);
                dbOnlyRoute.setRedisBucket(defaultBucket(sceneId, slotId));
                dbOnlyRoute.setStatus("CLOSED");
                dbOnlyRoute.setPublishedAt(now);
                routeMapper().insert(dbOnlyRoute);

                // Step 7：旧代次授权全部废弃。即使 Redis/JVM 已经消费一部分，
                // 记录也只用于审计；未消费部分永久跳过，不能重新安装。
                rangeGrantMapper().abandonRangesForEpoch(
                        sceneId, slotId, slot.getEpoch(), now);

                // Step 8：审计与状态变化同事务提交。actualEpoch 记录新代次，
                // detail 保存操作者和故障原因，供事故复盘。
                insertControl(UUID.randomUUID().toString(), sceneId, slotId,
                        "PROMOTE_EPOCH_DB_ONLY", expectedEpoch, newEpoch,
                        operator, "SUCCESS", "reason=" + reason);

                // Step 9：回读新状态，返回给控制面确认切换结果。
                return toSlot(slotStateMapper().selectBySceneAndSlot(sceneId, slotId));
            }
        });
    }

    /**
     * 将 DB_ONLY 槽受控恢复到 NORMAL。
     *
     * <p>核心流程：</p>
     * <ol>
     *   <li>锁定场景与槽，并确认 ACTIVE 的 UNIQUE_TREND 契约；</li>
     *   <li>校验当前状态必须是 DB_ONLY，expectedEpoch / expectedRouteVersion
     *       必须精确匹配；</li>
     *   <li>CAS 提升 routeVersion，但不提升 epoch，也不修改 authorized_end；</li>
     *   <li>关闭旧 DB_ONLY 路由并发布新的 ACTIVE Redis 路由；</li>
     *   <li>废弃当前代次仍活跃的 DB_ONLY 小批授权，未消费尾部永久跳号；</li>
     *   <li>写控制审计并回读新槽状态。</li>
     * </ol>
     *
     * <p>调用方必须先确认新的 Redis bucket 已经重建且旧 DB_ONLY 补段入口
     * 停止。DB 无法验证网络隔离，只能通过 routeVersion fencing 阻止晚到的
     * 旧路由请求继续扩大边界。</p>
     */
    @Override
    public SlotState resumeSlotFromDbOnly(final String sceneId,
                                          final int slotId,
                                          final long expectedEpoch,
                                          final long expectedRouteVersion,
                                          final String newRedisBucket,
                                          final String operator,
                                          final String reason) {
        if (operator == null || operator.trim().isEmpty()) {
            throw new AegisIdException("operator must not be empty");
        }
        if (newRedisBucket == null || newRedisBucket.trim().isEmpty()) {
            throw new AegisIdException("new redis bucket must not be empty");
        }
        return transactionTemplate.execute(new TransactionCallback<SlotState>() {
            @Override
            public SlotState doInTransaction(TransactionStatus status) {
                // Step 1：锁定场景和槽，避免恢复与关闭、授权或再次切换并发。
                Scene scene = lockScene(sceneId);
                requireUniqueTrendScene(scene, "resumeSlotFromDbOnly");
                SlotState slot = lockSlot(sceneId, slotId);
                if (scene.getStatus() != SceneStatus.ACTIVE) {
                    throw new AegisIdException("scene is not active: " + sceneId);
                }

                // Step 2：只允许 DB_ONLY 恢复。普通 FROZEN 必须走 resumeSlot，
                // 因为它没有 DB_ONLY 小批废弃和新路由发布语义。
                if (slot.getRuntimeState() != SlotRuntimeState.DB_ONLY) {
                    throw new AegisIdException(
                            "slot must be DB_ONLY before recovery: "
                                    + slot.getRuntimeState());
                }
                if (slot.getEpoch() != expectedEpoch
                        || slot.getRouteVersion() != expectedRouteVersion) {
                    throw new AegisIdException(
                            "stale db-only recovery identity: expectedEpoch="
                                    + expectedEpoch + ", actualEpoch="
                                    + slot.getEpoch() + ", expectedRouteVersion="
                                    + expectedRouteVersion + ", actualRouteVersion="
                                    + slot.getRouteVersion());
                }

                Date now = now();
                long newRouteVersion = slot.getRouteVersion() + 1L;

                // Step 3：核心 CAS。恢复只推进 routeVersion 和运行状态，
                // 不推进 authorized_end，避免把“恢复”误实现成安全前沿偏移。
                int updated = slotStateMapper().resumeSlotFromDbOnly(
                        sceneId, slotId, slot.getEpoch(),
                        slot.getRouteVersion(), newRouteVersion,
                        SlotRuntimeState.NORMAL.name(), slot.getVersion(), now);
                if (updated != 1) {
                    throw new AegisIdException(
                            "slot state changed during db-only recovery");
                }

                // Step 4：确保 DB_ONLY 路由保持 CLOSED。正常提升时它已经是
                // CLOSED；这里幂等执行，防止历史数据或人工操作留下 ACTIVE。
                routeMapper().closeRoute(sceneId, slotId,
                        slot.getRouteVersion(), slot.getEpoch());

                // Step 5：发布新 routeVersion 的 ACTIVE 路由。后续 Redis 安装
                // 必须携带新版本；旧 DB_ONLY 请求会被身份校验拒绝。
                RouteEntity normalRoute = new RouteEntity();
                normalRoute.setSceneId(sceneId);
                normalRoute.setSlotId(slotId);
                normalRoute.setRouteVersion(newRouteVersion);
                normalRoute.setEpoch(slot.getEpoch());
                normalRoute.setRedisBucket(newRedisBucket.trim());
                normalRoute.setStatus("ACTIVE");
                normalRoute.setPublishedAt(now);
                routeMapper().insert(normalRoute);

                // Step 6：当前代次的 DB_ONLY 小批全部废弃。JVM 已拿到的本地
                // 存量可以继续消费，但这些 range 不能再被安装到新 Redis；
                // 未消费尾部永久跳号。
                rangeGrantMapper().abandonRangesForEpoch(
                        sceneId, slotId, slot.getEpoch(), now);

                // Step 7：审计与状态变化同事务提交。
                insertControl(UUID.randomUUID().toString(), sceneId, slotId,
                        "RESUME_SLOT_FROM_DB_ONLY", slot.getEpoch(),
                        slot.getEpoch(), operator, "SUCCESS",
                        "bucket=" + newRedisBucket.trim() + ",reason=" + reason);

                // Step 8：回读权威状态，供控制面确认恢复结果。
                return toSlot(slotStateMapper().selectBySceneAndSlot(
                        sceneId, slotId));
            }
        });
    }

    /** 关闭场景。关闭后禁止创建槽和授权，历史 ID 仍可审计。 */
    @Override
    public void closeScene(final String sceneId) {
        transactionTemplate.execute(new TransactionCallback<Void>() {
            @Override
            public Void doInTransaction(TransactionStatus status) {
                // Step 1：行锁读取场景当前状态，避免并发关闭或状态覆盖。
                Scene scene = lockScene(sceneId);

                // Step 2：条件更新 ACTIVE -> CLOSED。影响行数不是 1 表示
                // 并发方已经修改状态，本事务回滚。
                int updated = sceneMapper().updateStatus(sceneId, scene.getStatus().name(),
                        SceneStatus.CLOSED.name(), now());
                if (updated != 1) {
                    throw new AegisIdException("scene state changed during close");
                }

                // Step 3：严格连号场景必须同步关闭独立序列行。
                // 场景行和序列行同事务提交，避免出现“场景 CLOSED 但序列
                // 仍 ACTIVE”的混合状态；后者可能让调用方误以为仍可发号。
                if (scene.getMode() == IdMode.STRICT_CONTIGUOUS) {
                    int sequenceUpdated = strictSequenceMapper().updateStatus(
                            sceneId, "ACTIVE", "CLOSED", now());
                    if (sequenceUpdated != 1) {
                        throw new AegisIdException(
                                "strict sequence state changed during close");
                    }
                }

                // Step 4：控制操作与状态变化同事务提交，形成可审计记录。
                insertControl(UUID.randomUUID().toString(), sceneId, null, "CLOSE_SCENE",
                        0L, 0L, "system", "SUCCESS", "scene closed");
                return null;
            }
        });
    }

    @Override
    public Scene getScene(String sceneId) {
        Scene scene = toScene(sceneMapper().selectBySceneId(sceneId));
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        return scene;
    }

    @Override
    public List<Scene> listScenes(SceneQuery query) {
        if (query == null) {
            throw new AegisIdException("query must not be null");
        }
        // 查询对象自身完成分页边界校验；DB 层不再接受超大 limit。
        query.validate();
        List<Scene> result = new ArrayList<Scene>();
        for (SceneEntity entity : sceneMapper().list(query)) {
            result.add(toScene(entity));
        }
        return result;
    }

    @Override
    public List<SlotState> listSlots(String sceneId) {
        // 先确认场景存在。未知场景必须表现为 404，不能等价为空槽列表。
        if (sceneMapper().selectBySceneId(sceneId) == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        List<SlotState> result = new ArrayList<SlotState>();
        for (SlotStateEntity entity : slotStateMapper().listBySceneId(sceneId)) {
            result.add(toSlot(entity));
        }
        return result;
    }

    @Override
    public SlotState getSlotState(String sceneId, int slotId) {
        SlotState slot = toSlot(slotStateMapper().selectBySceneAndSlot(sceneId, slotId));
        if (slot == null) {
            throw new AegisIdException("slot not found: " + sceneId + "#" + slotId);
        }
        return slot;
    }

    @Override
    public RangeGrant getRangeGrant(String rangeId) {
        RangeGrant grant = toRangeGrant(rangeGrantMapper().selectByRangeId(rangeId));
        if (grant == null) {
            throw new AegisIdException("range grant not found: " + rangeId);
        }
        return grant;
    }

    @Override
    public AllocObservation getAllocObservation(String allocId) {
        AllocObservation observation = toAllocObservation(
                allocObservationMapper().selectByAllocId(allocId));
        if (observation == null) {
            throw new AegisIdException("allocation not found: " + allocId);
        }
        return observation;
    }

    @Override
    public List<RangeGrant> listRangeGrants(String sceneId) {
        List<RangeGrant> result = new ArrayList<RangeGrant>();
        for (RangeGrantEntity entity : rangeGrantMapper().listBySceneId(sceneId)) {
            result.add(toRangeGrant(entity));
        }
        return result;
    }

    @Override
    public List<AllocObservation> listAllocObservations(String sceneId) {
        List<AllocObservation> result = new ArrayList<AllocObservation>();
        for (AllocObservationEntity entity : allocObservationMapper().listBySceneId(sceneId)) {
            result.add(toAllocObservation(entity));
        }
        return result;
    }

    /**
     * 授权状态机迁移。
     *
     * <p>终态不允许再次迁移；更新必须带旧状态，防止并发安装、关闭或废弃操作
     * 互相覆盖。目标状态非法时由数据库更新影响行数暴露，事务回滚。</p>
     */
    private RangeGrant transitionRange(final String rangeId, final RangeGrantStatus target) {
        return transactionTemplate.execute(new TransactionCallback<RangeGrant>() {
            @Override
            public RangeGrant doInTransaction(TransactionStatus status) {
                // Step 1：读取授权当前状态。状态机迁移必须从已知旧状态出发。
                RangeGrantEntity entity = rangeGrantMapper().selectByRangeId(rangeId);
                if (entity == null) {
                    throw new AegisIdException("range grant not found: " + rangeId);
                }
                RangeGrantStatus current = RangeGrantStatus.valueOf(entity.getStatus());

                // Step 2：ABANDONED / CLOSED 是审计终态，禁止再次迁移，
                // 防止已废弃区间被重新解释为可安装或可消费。
                if (current == RangeGrantStatus.ABANDONED
                        || current == RangeGrantStatus.CLOSED) {
                    throw new AegisIdException("range is terminal: " + rangeId);
                }

                // Step 3：条件更新 oldStatus -> target。并发迁移只能有一个成功；
                // 失败方收 0 行并回滚，不能覆盖另一个状态机的推进。
                int updated = rangeGrantMapper().updateStatus(rangeId, entity.getStatus(),
                        target.name(), now());
                if (updated != 1) {
                    throw new AegisIdException("range state changed during transition");
                }
                // Step 4：返回迁移后的授权，供调用方继续执行安装或消费流程。
                return toRangeGrant(rangeGrantMapper().selectByRangeId(rangeId));
            }
        });
    }

    /**
     * 执行槽级控制动作，并写控制审计。
     *
     * <p>控制操作必须在槽行锁内完成。若无法确认 Redis 旧入口已经停止，
     * 应保持 FROZEN，而不是自动恢复或提升新代次。</p>
     */
    private void controlSlot(final String sceneId, final int slotId,
                             final SlotRuntimeState target, final String operationType) {
        transactionTemplate.execute(new TransactionCallback<Void>() {
            @Override
            public Void doInTransaction(TransactionStatus status) {
                // Step 1：锁定场景契约，严格连号场景禁止进入通用槽控制流程。
                Scene scene = lockScene(sceneId);
                requireUniqueTrendScene(scene, operationType);

                // Step 1：锁定槽状态，读取当前 epoch 和乐观锁版本。
                SlotState slot = lockSlot(sceneId, slotId);

                // Step 2：条件更新运行状态。epoch/version 不匹配时影响行数为 0，
                // 说明并发控制操作已发生，当前动作失败并回滚。
                int updated = slotStateMapper().updateRuntimeState(sceneId, slotId,
                        slot.getEpoch(), slot.getVersion(), target.name(), now());
                if (updated != 1) {
                    throw new AegisIdException("slot state changed during control operation");
                }

                // Step 3：控制操作必须留下审计。这里记录实际 epoch；
                // 如果未来扩展为提升 epoch，expectedEpoch 也必须如实落库。
                insertControl(UUID.randomUUID().toString(), sceneId, slotId, operationType,
                        slot.getEpoch(), slot.getEpoch(), "system", "SUCCESS", null);
                return null;
            }
        });
    }

    private Scene lockScene(String sceneId) {
        return toScene(sceneMapper().selectBySceneIdForUpdate(sceneId));
    }

    private SlotState lockSlot(String sceneId, int slotId) {
        SlotState slot = toSlot(slotStateMapper().selectBySceneAndSlotForUpdate(sceneId, slotId));
        if (slot == null) {
            throw new AegisIdException("slot not found: " + sceneId + "#" + slotId);
        }
        return slot;
    }

    private void insertControl(String operationId, String sceneId, Integer slotId,
                               String operationType, long expectedEpoch, long actualEpoch,
                               String operator, String result, String detail) {
        ControlOperationEntity operation = new ControlOperationEntity();
        operation.setOperationId(operationId);
        operation.setSceneId(sceneId);
        operation.setSlotId(slotId);
        operation.setOperationType(operationType);
        operation.setExpectedEpoch(expectedEpoch);
        operation.setActualEpoch(actualEpoch);
        operation.setOperator(operator);
        operation.setResult(result);
        operation.setDetail(detail);
        operation.setCreatedAt(now());
        controlOperationMapper().insert(operation);
    }

    private SceneMapper sceneMapper() {
        return sqlSessionTemplate.getMapper(SceneMapper.class);
    }

    private SlotStateMapper slotStateMapper() {
        return sqlSessionTemplate.getMapper(SlotStateMapper.class);
    }

    private RouteMapper routeMapper() {
        return sqlSessionTemplate.getMapper(RouteMapper.class);
    }

    private RangeGrantMapper rangeGrantMapper() {
        return sqlSessionTemplate.getMapper(RangeGrantMapper.class);
    }

    private AllocObservationMapper allocObservationMapper() {
        return sqlSessionTemplate.getMapper(AllocObservationMapper.class);
    }

    private StrictSequenceMapper strictSequenceMapper() {
        return sqlSessionTemplate.getMapper(StrictSequenceMapper.class);
    }

    private ControlOperationMapper controlOperationMapper() {
        return sqlSessionTemplate.getMapper(ControlOperationMapper.class);
    }

    private static void validateSceneInput(String sceneId, IdMode mode, IdLayout layout,
                                           long initialLocalSeq) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new AegisIdException("sceneId must not be empty");
        }
        if (mode == null) {
            throw new AegisIdException("mode must not be null");
        }
        if (layout == null) {
            throw new AegisIdException("layout must not be null");
        }
        if (initialLocalSeq < 0 || initialLocalSeq > layout.maxSequence()) {
            throw new AegisIdException("initialLocalSeq out of range");
        }
    }

    /**
     * 严格连号场景不允许走通用号段路径。
     *
     * <p>两种模式的 SLA 不同：UNIQUE_TREND 允许预占、跳号和 Redis 拆段；
     * STRICT_CONTIGUOUS 只允许事务内串行推进。这里的显式拒绝用于防止
     * 业务误把严格场景挂到 slot / range / Redis 链路上。</p>
     */
    private static void requireUniqueTrendScene(Scene scene, String operation) {
        if (scene.getMode() != IdMode.UNIQUE_TREND) {
            throw new AegisIdException(operation
                    + " only supports UNIQUE_TREND scenes, current mode="
                    + scene.getMode());
        }
    }

    private static void validateSlotInput(Scene scene, int slotId, long epoch,
                                          long routeVersion, String owner) {
        if (slotId < 0 || slotId > scene.getLayout().maxSlotId()) {
            throw new AegisIdException("slotId out of range: " + slotId);
        }
        if (epoch <= 0 || routeVersion <= 0) {
            throw new AegisIdException("epoch and routeVersion must be positive");
        }
        if (owner == null || owner.trim().isEmpty()) {
            throw new AegisIdException("owner must not be empty");
        }
    }

    private static boolean sameAuthorization(RangeGrantEntity grant, String sceneId,
                                             int slotId, long size, String owner,
                                             String fingerprint) {
        return grant.getSceneId().equals(sceneId)
                && grant.getSlotId() == slotId
                && grant.getEnd() - grant.getStart() == size
                && grant.getOwner().equals(owner)
                && grant.getRequestFingerprint().equals(fingerprint);
    }

    private static boolean sameObservation(AllocObservation left, AllocObservation right) {
        return left.getAllocId().equals(right.getAllocId())
                && left.getSceneId().equals(right.getSceneId())
                && left.getSlotId() == right.getSlotId()
                && left.getEpoch() == right.getEpoch()
                && left.getRangeId().equals(right.getRangeId())
                && left.getStart() == right.getStart()
                && left.getEnd() == right.getEnd()
                && left.getConsumer().equals(right.getConsumer());
    }

    private static String defaultBucket(String sceneId, int slotId) {
        return "redis:" + sceneId + "-" + slotId;
    }

    private static Date now() {
        return new Date();
    }

    private static Scene toScene(SceneEntity entity) {
        if (entity == null) {
            return null;
        }
        return new Scene(entity.getSceneId(), IdMode.valueOf(entity.getMode()),
                IdLayout.valueOf(entity.getIdLayoutVersion()), entity.getInitialLocalSeq(),
                entity.getOwnerApp(), SceneStatus.valueOf(entity.getSceneStatus()));
    }

    private static SlotState toSlot(SlotStateEntity entity) {
        if (entity == null) {
            return null;
        }
        return new SlotState(entity.getSceneId(), entity.getSlotId(), entity.getEpoch(),
                entity.getRouteVersion(), SlotRuntimeState.valueOf(entity.getRuntimeState()),
                entity.getAuthorizedEnd(), entity.getAuthorizedEnd(), entity.getOwner(),
                entity.getVersion());
    }

    private static RangeGrant toRangeGrant(RangeGrantEntity entity) {
        if (entity == null) {
            return null;
        }
        return new RangeGrant(entity.getRangeId(), entity.getSceneId(), entity.getSlotId(),
                entity.getEpoch(), entity.getStart(), entity.getEnd(), entity.getOwner(),
                entity.getRequestFingerprint(), RangeGrantStatus.valueOf(entity.getStatus()));
    }

    private static AllocObservation toAllocObservation(AllocObservationEntity entity) {
        if (entity == null) {
            return null;
        }
        return new AllocObservation(entity.getAllocId(), entity.getSceneId(),
                entity.getSlotId(), entity.getEpoch(), entity.getRangeId(),
                entity.getStart(), entity.getEnd(), entity.getConsumer(),
                entity.getRequestFingerprint(), AllocStatus.valueOf(entity.getObservedStatus()));
    }

    private static AllocObservationEntity toAllocObservationEntity(
            AllocObservation observation, Date collectedAt) {
        AllocObservationEntity entity = new AllocObservationEntity();
        entity.setAllocId(observation.getAllocId());
        entity.setSceneId(observation.getSceneId());
        entity.setSlotId(observation.getSlotId());
        entity.setEpoch(observation.getEpoch());
        entity.setRangeId(observation.getRangeId());
        entity.setStart(observation.getStart());
        entity.setEnd(observation.getEnd());
        entity.setConsumer(observation.getConsumer());
        entity.setRequestFingerprint(observation.getRequestFingerprint());
        entity.setObservedStatus(observation.getStatus().name());
        entity.setCollectedAt(collectedAt);
        return entity;
    }
}
