package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 带指标的发号服务装饰器。
 *
 * <p>该类只包裹应用热路径中的 {@code nextId(sceneId, slotId)}：
 * 成功、失败和耗时分别输出到 Micrometer。管理面方法不额外埋点，
 * 避免管理 API 的低频调用稀释发号链路指标。</p>
 */
public final class MetricsAegisIdService implements AegisIdService {
    /** 被包装的真实服务；所有非热路径方法直接透传。 */
    private final AegisIdService delegate;

    /** Micrometer 注册表；由宿主应用的 Actuator 环境提供。 */
    private final MeterRegistry meterRegistry;

    /** nextId 成功计数，tag result=success。 */
    private final Counter successCounter;

    /** nextId 异常计数，tag result=error。 */
    private final Counter errorCounter;

    /** nextId 耗时分布。 */
    private final Timer nextIdTimer;

    public MetricsAegisIdService(AegisIdService delegate, MeterRegistry meterRegistry) {
        if (delegate == null) {
            throw new IllegalArgumentException("delegate must not be null");
        }
        if (meterRegistry == null) {
            throw new IllegalArgumentException("meterRegistry must not be null");
        }
        this.delegate = delegate;
        this.meterRegistry = meterRegistry;
        this.successCounter = Counter.builder("aegis.id.next.result")
                .tag("result", "success")
                .description("Aegis ID local nextId invocations")
                .register(meterRegistry);
        this.errorCounter = Counter.builder("aegis.id.next.result")
                .tag("result", "error")
                .description("Aegis ID local nextId invocations")
                .register(meterRegistry);
        this.nextIdTimer = Timer.builder("aegis.id.next.duration")
                .description("Aegis ID local nextId latency")
                .register(meterRegistry);
    }

    @Override
    public long nextId(String sceneId, int slotId) {
        long startedAt = System.nanoTime();
        try {
            long value = delegate.nextId(sceneId, slotId);
            successCounter.increment();
            return value;
        } catch (RuntimeException error) {
            errorCounter.increment();
            throw error;
        } finally {
            // 计时覆盖成功与失败两条路径；异常路径也要能定位补段超时或本地耗尽。
            nextIdTimer.record(System.nanoTime() - startedAt, TimeUnit.NANOSECONDS);
        }
    }

    @Override
    public Scene createScene(String sceneId, IdMode mode, IdLayout layout,
            long initialLocalSeq, String ownerApp) {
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
        return delegate.authorize(sceneId, slotId, rangeId, size, owner,
                requestFingerprint);
    }

    @Override
    public AllocObservation allocate(String sceneId, int slotId, String allocId,
            int size, String consumer) {
        return delegate.allocate(sceneId, slotId, allocId, size, consumer);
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
            long expectedEpoch, long safeAuthorizedEnd, String operator, String reason) {
        return delegate.promoteEpochToDbOnly(sceneId, slotId, expectedEpoch,
                safeAuthorizedEnd, operator, reason);
    }

    @Override
    public SlotState resumeSlotFromDbOnly(String sceneId, int slotId,
            long expectedEpoch, long expectedRouteVersion, String newRedisBucket,
            String operator, String reason) {
        // 指标装饰器只覆盖 nextId 热路径。DB_ONLY 恢复属于低频高危控制面操作，
        // 必须完整透传所有 fencing 参数，避免装饰层丢失身份校验信息。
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
}
