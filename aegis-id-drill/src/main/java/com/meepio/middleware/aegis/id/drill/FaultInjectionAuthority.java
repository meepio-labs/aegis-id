package com.meepio.middleware.aegis.id.drill;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.authority.AegisIdAuthority;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import java.util.List;

/**
 * DB 权威层的确定性故障注入代理。
 *
 * <p>该类只用于故障演练，不包含任何恢复逻辑。它的职责是把一次调用精确地
 * 拆成“目标动作已经发生”和“调用方看到响应”两个阶段，然后在指定阶段抛出
 * 异常，模拟真实分布式系统中最难排查的窗口。</p>
 *
 * <p>典型执行流程（以 authorize 响应丢失为例）：</p>
 * <pre>
 * 1. LayeredAegisIdService 先持久化 rangeId=REQUESTED
 * 2. 本代理调用真实 authority.authorize(...)
 * 3. DB 已经提交 range grant，并推进 authorized_end
 * 4. 本代理在返回前抛出 AegisIdException
 * 5. 上层把 rangeId 意图标记为 UNCERTAIN
 * 6. 重试必须继续使用同一个 rangeId，DB 幂等返回原授权
 * </pre>
 */
public final class FaultInjectionAuthority implements AegisIdAuthority {

    /** 故障发生点：必须在目标动作之前，还是目标动作已经成功之后。 */
    public enum FailurePoint {
        /** 未调用 DB 前失败；目标状态一定没有变化。 */
        AUTHORIZE_BEFORE_COMMIT,
        /** DB 已提交后丢响应；目标状态已经变化，但调用方不知道。 */
        AUTHORIZE_AFTER_COMMIT
    }

    /** 被包装的真实 DB 权威实现，例如内存版或 MyBatis 实现。 */
    private final AegisIdAuthority delegate;

    /** 当前注入的故障点；NONE 之外最多同时存在一个，避免测试语义不清。 */
    private FailurePoint failurePoint = null;

    /** 剩余故障次数；默认为 0 表示不注入。 */
    private int remainingFailures;

    /** 已触发故障次数，用于断言测试确实进入了预期窗口。 */
    private int triggeredFailures;

    public FaultInjectionAuthority(AegisIdAuthority delegate) {
        if (delegate == null) {
            throw new AegisIdException("delegate authority must not be null");
        }
        this.delegate = delegate;
    }

    /** 注入一次 authorize 响应丢失：DB 提交成功，但调用方收到异常。 */
    public synchronized void failOnAuthorizeResponseOnce() {
        this.failurePoint = FailurePoint.AUTHORIZE_AFTER_COMMIT;
        this.remainingFailures = 1;
    }

    /** 注入一次 authorize 请求未达 DB：目标状态不会变化。 */
    public synchronized void failBeforeAuthorizeOnce() {
        this.failurePoint = FailurePoint.AUTHORIZE_BEFORE_COMMIT;
        this.remainingFailures = 1;
    }

    /** 已触发故障次数。测试可据此证明异常不是其他路径造成的。 */
    public synchronized int getTriggeredFailures() {
        return triggeredFailures;
    }

    @Override
    public Scene createScene(String sceneId, IdMode mode, IdLayout layout,
                              long initialLocalSeq, String ownerApp) {
        // 场景契约创建不属于当前注入点，直接透传。
        return delegate.createScene(sceneId, mode, layout, initialLocalSeq, ownerApp);
    }

    @Override
    public SlotState createSlot(String sceneId, int slotId, long epoch,
                                long routeVersion, String owner) {
        return delegate.createSlot(sceneId, slotId, epoch, routeVersion, owner);
    }

    @Override
    public RangeGrant authorize(String sceneId, int slotId, String rangeId,
                                long size, String owner, String requestFingerprint) {
        // 第 1 步：请求未达 DB 的故障。此时可以安全换一次网络重试，
        // 但 Aegis ID 协议仍要求复用同一个 rangeId，避免并发双写。
        if (shouldFail(FailurePoint.AUTHORIZE_BEFORE_COMMIT)) {
            throw new AegisIdException("injected db authorize request loss");
        }

        // 第 2 步：真实 DB 提交。这里之后状态已经持久化。
        RangeGrant grant = delegate.authorize(sceneId, slotId, rangeId, size,
                owner, requestFingerprint);

        // 第 3 步：提交后丢响应。调用方不能知道 DB 结果，只能把 rangeId
        // 标记为 UNCERTAIN，并用同一个 rangeId 查询或重试。
        if (shouldFail(FailurePoint.AUTHORIZE_AFTER_COMMIT)) {
            throw new AegisIdException("injected db authorize response loss");
        }
        return grant;
    }

    @Override
    public RangeGrant markRangeInstalled(String rangeId) {
        return delegate.markRangeInstalled(rangeId);
    }

    @Override
    public RangeGrant markRangeConsuming(String rangeId) {
        return delegate.markRangeConsuming(rangeId);
    }

    @Override
    public RangeGrant markRangeClosed(String rangeId) {
        return delegate.markRangeClosed(rangeId);
    }

    @Override
    public AllocObservation recordAllocation(AllocObservation observation) {
        return delegate.recordAllocation(observation);
    }

    @Override
    public void freezeSlot(String sceneId, int slotId) {
        delegate.freezeSlot(sceneId, slotId);
    }

    @Override
    public void resumeSlot(String sceneId, int slotId) {
        delegate.resumeSlot(sceneId, slotId);
    }

    @Override
    public SlotState promoteEpochToDbOnly(String sceneId, int slotId,
                                          long expectedEpoch,
                                          long safeAuthorizedEnd, String operator,
                                          String reason) {
        return delegate.promoteEpochToDbOnly(sceneId, slotId, expectedEpoch,
                safeAuthorizedEnd, operator, reason);
    }

    @Override
    public SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
                                          long expectedEpoch,
                                          long expectedRouteVersion,
                                          String newRedisBucket,
                                          String operator, String reason) {
        return delegate.resumeSlotFromDbOnly(sceneId, slotId, expectedEpoch,
                expectedRouteVersion, newRedisBucket, operator, reason);
    }

    @Override
    public void closeScene(String sceneId) {
        delegate.closeScene(sceneId);
    }

    @Override
    public Scene getScene(String sceneId) {
        return delegate.getScene(sceneId);
    }

    @Override
    public List<Scene> listScenes(SceneQuery query) {
        // 查询不是故障注入点。保持直接透传，避免把只读控制面查询
        // 错误地演练成状态改变路径。
        return delegate.listScenes(query);
    }

    @Override
    public List<SlotState> listSlots(String sceneId) {
        return delegate.listSlots(sceneId);
    }

    @Override
    public SlotState getSlotState(String sceneId, int slotId) {
        return delegate.getSlotState(sceneId, slotId);
    }

    @Override
    public RangeGrant getRangeGrant(String rangeId) {
        return delegate.getRangeGrant(rangeId);
    }

    @Override
    public AllocObservation getAllocObservation(String allocId) {
        return delegate.getAllocObservation(allocId);
    }

    @Override
    public List<RangeGrant> listRangeGrants(String sceneId) {
        return delegate.listRangeGrants(sceneId);
    }

    @Override
    public List<AllocObservation> listAllocObservations(String sceneId) {
        return delegate.listAllocObservations(sceneId);
    }

    /** 判断并消费一次注入；只有故障点和剩余次数都匹配时才触发。 */
    private synchronized boolean shouldFail(FailurePoint expected) {
        if (failurePoint != expected || remainingFailures <= 0) {
            return false;
        }
        remainingFailures--;
        triggeredFailures++;
        return true;
    }
}
