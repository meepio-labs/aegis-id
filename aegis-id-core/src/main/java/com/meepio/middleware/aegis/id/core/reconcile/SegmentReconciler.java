package com.meepio.middleware.aegis.id.core.reconcile;

import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;

import java.util.ArrayList;
import java.util.List;

/**
 * DB 权威与 Redis 拆段状态的最小对账器。
 *
 * <p>对账器是只读控制面组件：它比较 DB 授权、DB alloc 观测和 Redis 快照，
 * 输出结构化 issue，但不修改 epoch、cursor、授权状态或 Redis Key。这样可以把
 * “发现问题”和“执行恢复”分开，避免自动补偿引入新的重叠窗口。</p>
 *
 * <p>核心执行流程：</p>
 * <ol>
 *   <li>读取 DB 槽状态、range 授权和 alloc 观测；</li>
 *   <li>校验 DB 授权边界和区间不重叠；</li>
 *   <li>读取 Redis 槽级 state 快照，比较 epoch、routeVersion、range 和 cursor；</li>
 *   <li>逐个查询 OBSERVED / UNCERTAIN 的 allocId，比较 Redis 幂等记录；</li>
 *   <li>返回不可变报告，由调用方决定告警、冻结或人工恢复。</li>
 * </ol>
 */
public final class SegmentReconciler {
    private final AegisIdAuthority authority;
    private final SegmentAllocator allocator;

    public SegmentReconciler(AegisIdAuthority authority, SegmentAllocator allocator) {
        if (authority == null) {
            throw new IllegalArgumentException("authority must not be null");
        }
        if (allocator == null) {
            throw new IllegalArgumentException("allocator must not be null");
        }
        this.authority = authority;
        this.allocator = allocator;
    }

    /**
     * 对账一个逻辑槽。
     *
     * <p>方法内所有异常都不吞掉：DB 或 Redis 无法读取时，调用方应把本次任务
     * 视为执行失败并触发基础设施告警，而不是生成一份假的 healthy 报告。</p>
     */
    public ReconciliationReport reconcile(String sceneId, int slotId) {
        List<ReconciliationIssue> issues = new ArrayList<ReconciliationIssue>();

        // Step 1：读取 DB 权威状态。slot.epoch / routeVersion 是本次比较基准。
        SlotState slot = authority.getSlotState(sceneId, slotId);
        List<RangeGrant> grants = rangeGrants(sceneId, slotId);

        // Step 2：先做 DB 内部不变量检查。若权威表自身不一致，继续比较 Redis
        // 没有意义，且应立即冻结而不是进入自动恢复。
        reconcileDbGrants(sceneId, slotId, slot, grants, issues);

        // Step 3：读取 Redis state。getState 是只读 Lua，不会推进任何游标。
        SegmentState redisState = allocator.getState(sceneId, slotId);
        if (redisState == null) {
            reconcileMissingRedisState(sceneId, slotId, grants, issues);
        } else {
            reconcileRedisState(sceneId, slotId, slot, grants, redisState, issues);
        }

        // Step 4：校验 DB 观测到的 allocId 是否仍能从 Redis 查到原区间。
        // OBSERVED 缺失怀疑主从回退；UNCERTAIN 缺失可能是原请求未执行。
        reconcileAllocations(sceneId, slotId, issues);

        return new ReconciliationReport(sceneId, slotId,
                System.currentTimeMillis(), issues);
    }

    private void reconcileDbGrants(String sceneId, int slotId, SlotState slot,
                                   List<RangeGrant> grants,
                                   List<ReconciliationIssue> issues) {
        for (RangeGrant grant : grants) {
            if (grant.getEnd() > slot.getAuthorizedEnd()) {
                issues.add(new ReconciliationIssue(
                        "DB_AUTHORIZED_END_TOO_SMALL",
                        ReconciliationSeverity.CRITICAL,
                        "range grant end exceeds slot authorized_end",
                        "authorized_end=" + slot.getAuthorizedEnd(),
                        "range=" + grant.getRangeId() + ", end=" + grant.getEnd()));
            }
            if (grant.getEpoch() > slot.getEpoch()) {
                issues.add(new ReconciliationIssue(
                        "DB_RANGE_EPOCH_AHEAD",
                        ReconciliationSeverity.CRITICAL,
                        "range grant epoch is ahead of slot epoch",
                        "slot epoch=" + slot.getEpoch(),
                        "range=" + grant.getRangeId() + ", epoch=" + grant.getEpoch()));
            }
        }

        // DB 唯一索引防止同起点重复授权，但这里仍检查活动区间是否重叠。
        // 该检查能暴露手工改数、迁移脚本错误或未来实现偏离协议的情况。
        for (int i = 0; i < grants.size(); i++) {
            for (int j = i + 1; j < grants.size(); j++) {
                RangeGrant left = grants.get(i);
                RangeGrant right = grants.get(j);
                if (isActiveRange(left) && isActiveRange(right)
                        && left.getStart() < right.getEnd()
                        && right.getStart() < left.getEnd()) {
                    issues.add(new ReconciliationIssue(
                            "DB_ACTIVE_RANGES_OVERLAP",
                            ReconciliationSeverity.CRITICAL,
                            "active range grants overlap",
                            "non-overlapping [start,end)",
                            left.getRangeId() + " and " + right.getRangeId()));
                }
            }
        }
    }

    private void reconcileMissingRedisState(String sceneId, int slotId,
                                            List<RangeGrant> grants,
                                            List<ReconciliationIssue> issues) {
        for (RangeGrant grant : grants) {
            if (grant.getStatus() == RangeGrantStatus.INSTALLED
                    || grant.getStatus() == RangeGrantStatus.CONSUMING) {
                issues.add(new ReconciliationIssue(
                        "REDIS_STATE_MISSING",
                        ReconciliationSeverity.CRITICAL,
                        "DB says range is installed but Redis state is missing",
                        "installed range=" + grant.getRangeId(),
                        "MISS"));
                return;
            }
        }
        // GRANTED 但尚未安装是正常状态，只输出 INFO，避免无意义告警。
        issues.add(new ReconciliationIssue(
                "REDIS_STATE_NOT_INSTALLED",
                ReconciliationSeverity.INFO,
                "Redis state is not installed for this slot",
                "optional installed state",
                "MISS"));
    }

    private void reconcileRedisState(String sceneId, int slotId, SlotState slot,
                                     List<RangeGrant> grants, SegmentState state,
                                     List<ReconciliationIssue> issues) {
        // Step 1：基础身份必须完全匹配，防止读错 bucket 或状态串槽。
        if (!sceneId.equals(state.getSceneId()) || state.getSlotId() != slotId) {
            issues.add(new ReconciliationIssue(
                    "REDIS_STATE_IDENTITY_MISMATCH",
                    ReconciliationSeverity.CRITICAL,
                    "Redis state identity does not match requested slot",
                    sceneId + "#" + slotId,
                    state.getSceneId() + "#" + state.getSlotId()));
            return;
        }

        // Step 2：比较 epoch。NORMAL / FROZEN / SUSPECT 下，Redis epoch 小于
        // DB epoch 都怀疑主从回退；DB_ONLY 下旧 state 会被隔离，降为 WARN。
        if (state.getEpoch() < slot.getEpoch()) {
            issues.add(new ReconciliationIssue(
                    "REDIS_EPOCH_ROLLBACK",
                    slot.getRuntimeState() == SlotRuntimeState.DB_ONLY
                            ? ReconciliationSeverity.WARN
                            : ReconciliationSeverity.CRITICAL,
                    "Redis epoch is behind DB epoch",
                    "epoch=" + slot.getEpoch(),
                    "epoch=" + state.getEpoch()));
        } else if (state.getEpoch() > slot.getEpoch()) {
            issues.add(new ReconciliationIssue(
                    "REDIS_EPOCH_AHEAD",
                    ReconciliationSeverity.CRITICAL,
                    "Redis epoch is ahead of DB authoritative epoch",
                    "epoch=" + slot.getEpoch(),
                    "epoch=" + state.getEpoch()));
        }

        // Step 3：routeVersion 与 epoch 分开比较，不能互相替代。
        if (state.getRouteVersion() < slot.getRouteVersion()) {
            issues.add(new ReconciliationIssue(
                    "REDIS_ROUTE_VERSION_ROLLBACK",
                    slot.getRuntimeState() == SlotRuntimeState.DB_ONLY
                            ? ReconciliationSeverity.WARN
                            : ReconciliationSeverity.CRITICAL,
                    "Redis route version is behind DB route version",
                    "routeVersion=" + slot.getRouteVersion(),
                    "routeVersion=" + state.getRouteVersion()));
        } else if (state.getRouteVersion() > slot.getRouteVersion()) {
            issues.add(new ReconciliationIssue(
                    "REDIS_ROUTE_VERSION_AHEAD",
                    ReconciliationSeverity.CRITICAL,
                    "Redis route version is ahead of DB route version",
                    "routeVersion=" + slot.getRouteVersion(),
                    "routeVersion=" + state.getRouteVersion()));
        }

        // Step 4：Redis 当前 range 必须能对应一条 DB 授权，且区间完全一致。
        RangeGrant matched = null;
        for (RangeGrant grant : grants) {
            if (grant.getRangeId().equals(state.getRangeId())) {
                matched = grant;
                break;
            }
        }
        if (matched == null) {
            issues.add(new ReconciliationIssue(
                    "REDIS_RANGE_NOT_IN_DB",
                    ReconciliationSeverity.CRITICAL,
                    "Redis rangeId does not exist in DB grants",
                    "DB range",
                    "rangeId=" + state.getRangeId()));
            return;
        }
        if (matched.getEpoch() != state.getEpoch()
                || matched.getStart() != state.getStart()
                || matched.getEnd() != state.getEnd()) {
            issues.add(new ReconciliationIssue(
                    "REDIS_RANGE_BOUNDARY_MISMATCH",
                    ReconciliationSeverity.CRITICAL,
                    "Redis installed range does not match DB grant",
                    "epoch=" + matched.getEpoch() + ", [" + matched.getStart()
                            + "," + matched.getEnd() + ")",
                    "epoch=" + state.getEpoch() + ", [" + state.getStart()
                            + "," + state.getEnd() + ")"));
        }
        if (matched.getStatus() == RangeGrantStatus.ABANDONED
                || matched.getStatus() == RangeGrantStatus.CLOSED) {
            issues.add(new ReconciliationIssue(
                    "REDIS_RANGE_IS_TERMINAL_IN_DB",
                    ReconciliationSeverity.CRITICAL,
                    "Redis still points to a terminal DB range",
                    "active range",
                    "rangeId=" + matched.getRangeId()
                            + ", status=" + matched.getStatus()));
        }

        // Step 5：cursor 只能在授权红线内。超过红线表示协议被破坏或状态损坏。
        if (state.getCursor() < state.getStart() || state.getCursor() > state.getEnd()) {
            issues.add(new ReconciliationIssue(
                    "REDIS_CURSOR_OUT_OF_RANGE",
                    ReconciliationSeverity.CRITICAL,
                    "Redis cursor is outside installed authorized range",
                    "[" + state.getStart() + "," + state.getEnd() + ")",
                    "cursor=" + state.getCursor()));
        }
    }

    private void reconcileAllocations(String sceneId, int slotId,
                                      List<ReconciliationIssue> issues) {
        for (AllocObservation observation : authority.listAllocObservations(sceneId)) {
            if (observation.getSlotId() != slotId
                    || observation.getStatus() == AllocStatus.CLOSED) {
                continue;
            }

            // 只读查询 alloc_id。MISS 与区间不一致分别代表不同的故障语义。
            Segment segment = allocator.getAllocation(sceneId, slotId,
                    observation.getAllocId());
            if (segment == null) {
                ReconciliationSeverity severity =
                        observation.getStatus() == AllocStatus.OBSERVED
                                ? ReconciliationSeverity.CRITICAL
                                : ReconciliationSeverity.WARN;
                issues.add(new ReconciliationIssue(
                        "REDIS_ALLOC_MISSING",
                        severity,
                        "DB observed allocation is missing in Redis",
                        "allocId=" + observation.getAllocId(),
                        "MISS"));
                continue;
            }
            if (!sameAllocation(observation, segment)) {
                issues.add(new ReconciliationIssue(
                        "REDIS_ALLOC_MISMATCH",
                        ReconciliationSeverity.CRITICAL,
                        "Redis allocation differs from DB observation",
                        "epoch=" + observation.getEpoch()
                                + ", range=" + observation.getRangeId()
                                + ", [" + observation.getStart()
                                + "," + observation.getEnd() + ")",
                        "epoch=" + segment.getEpoch()
                                + ", range=" + segment.getRangeId()
                                + ", [" + segment.getStart()
                                + "," + segment.getEnd() + ")"));
            }
        }
    }

    private List<RangeGrant> rangeGrants(String sceneId, int slotId) {
        List<RangeGrant> result = new ArrayList<RangeGrant>();
        for (RangeGrant grant : authority.listRangeGrants(sceneId)) {
            if (grant.getSlotId() == slotId) {
                result.add(grant);
            }
        }
        return result;
    }

    private static boolean isActiveRange(RangeGrant grant) {
        return grant.getStatus() == RangeGrantStatus.GRANTED
                || grant.getStatus() == RangeGrantStatus.INSTALLED
                || grant.getStatus() == RangeGrantStatus.CONSUMING;
    }

    private static boolean sameAllocation(AllocObservation observation, Segment segment) {
        return observation.getSceneId().equals(segment.getSceneId())
                && observation.getSlotId() == segment.getSlotId()
                && observation.getEpoch() == segment.getEpoch()
                && observation.getRangeId().equals(segment.getRangeId())
                && observation.getStart() == segment.getStart()
                && observation.getEnd() == segment.getEnd();
    }
}
