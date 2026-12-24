package com.meepio.middleware.aegis.id.server.web;

import com.meepio.middleware.aegis.id.boot.AegisIdProperties;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Aegis ID 数据面内置 Kubernetes 探针。
 *
 * <p>server 模块刻意不强制引入 Actuator，避免把一整套管理端点带入高并发
 * 数据面镜像。这里只提供 K8s 需要的两个最小端点，并固化平台探针语义：</p>
 * <ul>
 *   <li>liveness：只回答“进程是否还应该存活”，不检查 DB / Redis；</li>
 *   <li>readiness：只读检查 Aegis ID 权威目标，异常时摘流量而不是杀进程。</li>
 * </ul>
 *
 * <p>readiness 执行流程：</p>
 * <ol>
 *   <li>未配置 health target 时，只确认服务装配完成并返回 UP；</li>
 *   <li>配置 target 后，只读查询 scene 和 slot，不调用 nextId；</li>
 *   <li>scene / slot 不存在或读取异常，返回 503 并带 reason；</li>
 *   <li>scene CLOSED 或 slot FROZEN，返回 503；</li>
 *   <li>其余情况返回 200，供 kubelet 继续转发流量。</li>
 * </ol>
 */
@RestController
@RequestMapping("/actuator/health")
public final class AegisIdServerProbeController {
    /** 本地发号服务，仅执行只读查询。 */
    private final AegisIdService service;

    /** 健康探测目标配置。 */
    private final AegisIdProperties properties;

    public AegisIdServerProbeController(AegisIdService service,
            AegisIdProperties properties) {
        if (service == null) {
            throw new IllegalArgumentException("service must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        this.service = service;
        this.properties = properties;
    }

    /**
     * Kubernetes liveness / startup 探针。
     *
     * <p>能返回本端点说明 Web 容器和 Spring MVC 已可用。DB / Redis 抖动
     * 不允许触发容器重启，避免把依赖故障放大成全量 Pod 重建。</p>
     *
     * @return 200 + UP
     */
    @GetMapping("/liveness")
    public ResponseEntity<Map<String, Object>> liveness() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("status", "UP");
        body.put("probe", "liveness");
        return ResponseEntity.ok(body);
    }

    /**
     * Kubernetes readiness 探针。
     *
     * <p>该方法只读，绝不调用 nextId 消耗号码。配置目标后，以 DB 权威状态
     * 判断该实例是否适合继续承接流量。</p>
     *
     * @return 200 表示可接流量；503 表示需要摘除流量
     */
    @GetMapping("/readiness")
    public ResponseEntity<Map<String, Object>> readiness() {
        AegisIdProperties.Health health = properties.getHealth();
        String sceneId = health.getSceneId();
        Integer slotId = health.getSlotId();

        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("status", "UP");
        body.put("probe", "readiness");

        boolean sceneConfigured = sceneId != null && !sceneId.trim().isEmpty();
        if (!sceneConfigured) {
            body.put("targetConfigured", false);
            return ResponseEntity.ok(body);
        }
        if (slotId == null) {
            return unavailable(body, "HEALTH_SLOT_NOT_CONFIGURED");
        }

        body.put("targetConfigured", true);
        body.put("sceneId", sceneId);
        body.put("slotId", slotId);

        try {
            Scene scene = service.getScene(sceneId);
            if (scene == null) {
                return unavailable(body, "SCENE_NOT_FOUND");
            }
            SlotState slot = service.getSlotState(sceneId, slotId.intValue());
            if (slot == null) {
                return unavailable(body, "SLOT_NOT_FOUND");
            }

            body.put("sceneStatus", scene.getStatus().name());
            body.put("slotRuntimeState", slot.getRuntimeState().name());
            body.put("epoch", slot.getEpoch());
            body.put("routeVersion", slot.getRouteVersion());

            if (scene.getStatus() == SceneStatus.CLOSED
                    || slot.getRuntimeState() == SlotRuntimeState.FROZEN) {
                return unavailable(body, "ID_ISSUANCE_STOPPED");
            }
            return ResponseEntity.ok(body);
        } catch (RuntimeException error) {
            body.put("exception", error.getClass().getSimpleName());
            return unavailable(body, "READ_TARGET_FAILED");
        }
    }

    /**
     * 构造 503 响应。
     *
     * @param body 已填充的观测详情
     * @param reason 机器可读失败原因，便于值班和告警规则复用
     * @return 503 + OUT_OF_SERVICE
     */
    private ResponseEntity<Map<String, Object>> unavailable(
            Map<String, Object> body, String reason) {
        body.put("status", "OUT_OF_SERVICE");
        body.put("reason", reason);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
}
