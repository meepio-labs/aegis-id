package com.meepio.middleware.aegis.id.boot;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.config.AegisIdSettings;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.segment.SegmentAllocator;
import org.springframework.beans.factory.ObjectProvider;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Aegis ID 健康检查的通用探测逻辑。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>输出进程内 backend、mode、layout、consumer，证明 SDK 已完成装配；</li>
 *   <li>未配置 scene + slot 时，只报告装配状态，不猜测默认目标；</li>
 *   <li>配置目标后，读取 DB 场景和槽的权威状态；</li>
 *   <li>如果拆段器可用，读取 Redis 安装状态作为补充观测；</li>
 *   <li>CLOSED / FROZEN 返回 OUT_OF_SERVICE，读取失败返回 DOWN。</li>
 * </ol>
 *
 * <p>健康检查绝不调用 {@code nextId}。发号会真实消耗 ID，只读探针必须避免
 * 这种副作用；Redis 不可用也只作为观测缺失，权威停发状态仍由 DB 判断。</p>
 */
abstract class AegisIdHealthSupport {

    /** 发号服务门面，用于读取场景、槽状态和拆段观测。 */
    private final AegisIdService service;

    /** SDK 当前配置，用来报告 backend、mode、layout 和 consumer。 */
    private final AegisIdSettings settings;

    /** 健康检查目标配置；为空表示只探测装配状态。 */
    private final AegisIdProperties.Health properties;

    /**
     * 拆段器提供器。
     *
     * <p>使用 {@link ObjectProvider} 延迟解析，允许 MEMORY 后端或未启用
     * Redis 拆段的应用仍然暴露健康检查。</p>
     */
    private final ObjectProvider<SegmentAllocator> allocatorProvider;

    protected AegisIdHealthSupport(AegisIdService service, AegisIdSettings settings,
            AegisIdProperties.Health properties,
            ObjectProvider<SegmentAllocator> allocatorProvider) {
        this.service = service;
        this.settings = settings;
        this.properties = properties;
        this.allocatorProvider = allocatorProvider;
    }

    /**
     * 执行只读探测并返回版本中立的检查结果。
     *
     * @return 健康状态和详情，不包含任何发号副作用
     */
    protected final AegisIdHealthSnapshot healthSnapshot() {
        Map<String, Object> details = new LinkedHashMap<String, Object>();
        details.put("backend", settings.getBackend().name());
        details.put("mode", settings.getMode().name());
        details.put("layout", settings.getLayout().name());
        details.put("consumer", settings.getConsumer());

        if (!properties.hasTarget()) {
            details.put("targetConfigured", false);
            return AegisIdHealthSnapshot.up(details);
        }

        try {
            Scene scene = service.getScene(properties.getSceneId());
            if (scene == null) {
                details.put("reason", "SCENE_NOT_FOUND");
                details.put("sceneId", properties.getSceneId());
                return AegisIdHealthSnapshot.down(details, null);
            }

            SlotState slot = service.getSlotState(
                    properties.getSceneId(), properties.getSlotId());
            if (slot == null) {
                details.put("reason", "SLOT_NOT_FOUND");
                details.put("sceneId", properties.getSceneId());
                details.put("slotId", properties.getSlotId());
                return AegisIdHealthSnapshot.down(details, null);
            }

            details.put("targetConfigured", true);
            details.put("sceneStatus", scene.getStatus().name());
            details.put("slotRuntimeState", slot.getRuntimeState().name());
            details.put("epoch", slot.getEpoch());
            details.put("routeVersion", slot.getRouteVersion());
            details.put("authorizedEnd", slot.getAuthorizedEnd());

            SegmentState segmentState = readSegmentState();
            if (segmentState == null) {
                details.put("redisStateInstalled", false);
            } else {
                details.put("redisStateInstalled", true);
                details.put("redisEpoch", segmentState.getEpoch());
                details.put("redisRouteVersion", segmentState.getRouteVersion());
                details.put("redisCursor", segmentState.getCursor());
            }

            if (scene.getStatus() == SceneStatus.CLOSED
                    || slot.getRuntimeState() == SlotRuntimeState.FROZEN) {
                details.put("reason", "ID_ISSUANCE_STOPPED");
                details.put("sceneStatus", scene.getStatus().name());
                details.put("slotRuntimeState", slot.getRuntimeState().name());
                return AegisIdHealthSnapshot.outOfService(details);
            }
            return AegisIdHealthSnapshot.up(details);
        } catch (RuntimeException error) {
            details.put("reason", "READ_TARGET_FAILED");
            details.put("sceneId", properties.getSceneId());
            details.put("slotId", properties.getSlotId());
            return AegisIdHealthSnapshot.down(details, error);
        }
    }

    /**
     * 读取 Redis 拆段器状态。
     *
     * @return 当前安装状态；Redis 未装配、未安装或读取失败时返回 null
     */
    private SegmentState readSegmentState() {
        SegmentAllocator allocator = allocatorProvider.getIfAvailable();
        if (allocator == null) {
            return null;
        }
        try {
            return allocator.getState(properties.getSceneId(), properties.getSlotId());
        } catch (RuntimeException ignored) {
            // Redis 冷启动或尚未安装 range 时不把应用打成 DOWN。健康检查的
            // 核心目标仍是判断 DB 权威状态是否允许发号；拆段状态差异交给
            // 定时对账发现并告警。
            return null;
        }
    }
}
