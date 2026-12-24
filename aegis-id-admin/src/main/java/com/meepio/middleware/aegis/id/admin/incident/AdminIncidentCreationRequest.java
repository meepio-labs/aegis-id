package com.meepio.middleware.aegis.id.admin.incident;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 平台管理事件创建请求。
 *
 * <p>该对象是事件中心的“通用入口模型”。CRITICAL 对账监听器、生产观测
 * 告警评估器、后续路由异常探测器都可以复用同一套幂等落库和工单联动
 * 逻辑，避免每个来源都自行实现一套事件状态机。</p>
 *
 * <p>安全边界：请求只描述证据和建议，不携带任何可直接执行的控制面动作。
 * 观测告警推荐的动作仍必须由值班进入审批流，事件服务不会代为执行。</p>
 */
public final class AdminIncidentCreationRequest {

    /** 事件来源类型，例如 RECONCILIATION / OBSERVATION_ALERT。 */
    private final String sourceType;

    /**
     * 来源事件指纹。
     *
     * <p>指纹必须由调用方生成，并包含稳定业务键和去重窗口信息。同一指纹
     * 重放时事件中心返回既有事件，不创建第二条记录。</p>
     */
    private final String sourceFingerprint;

    /** 影响场景 ID。 */
    private final String sceneId;

    /** 影响逻辑槽 ID；全局观测类事件可使用固定值 0，但必须说明口径。 */
    private final int slotId;

    /** 事件级别。 */
    private final AdminIncidentSeverity severity;

    /** 触发事件的稳定错误码列表，用于列表聚合和后续统计分析。 */
    private final List<String> criticalCodes;

    /** 事件标题。 */
    private final String title;

    /** 事件摘要，必须说明当前证据、影响范围和建议动作。 */
    private final String summary;

    /** 推荐的恢复审批类型；仅是建议，不会自动创建审批单。 */
    private final String recommendedApprovalType;

    /** 推荐原因，用于解释为什么选择该恢复路径。 */
    private final String recommendationReason;

    public AdminIncidentCreationRequest(String sourceType,
                                        String sourceFingerprint,
                                        String sceneId,
                                        int slotId,
                                        AdminIncidentSeverity severity,
                                        List<String> criticalCodes,
                                        String title,
                                        String summary,
                                        String recommendedApprovalType,
                                        String recommendationReason) {
        this.sourceType = requireText(sourceType, "sourceType");
        this.sourceFingerprint = requireText(sourceFingerprint,
                "sourceFingerprint");
        this.sceneId = requireText(sceneId, "sceneId");
        if (slotId < 0 || slotId > 255) {
            throw new IllegalArgumentException("slotId must be between 0 and 255");
        }
        this.slotId = slotId;
        this.severity = Objects.requireNonNull(severity, "severity");
        this.criticalCodes = Collections.unmodifiableList(new ArrayList<String>(
                criticalCodes == null
                        ? Collections.<String>emptyList() : criticalCodes));
        this.title = requireText(title, "title");
        this.summary = requireText(summary, "summary");
        this.recommendedApprovalType = requireText(recommendedApprovalType,
                "recommendedApprovalType");
        this.recommendationReason = requireText(recommendationReason,
                "recommendationReason");
    }

    public String getSourceType() {
        return sourceType;
    }

    public String getSourceFingerprint() {
        return sourceFingerprint;
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public AdminIncidentSeverity getSeverity() {
        return severity;
    }

    public List<String> getCriticalCodes() {
        return criticalCodes;
    }

    public String getTitle() {
        return title;
    }

    public String getSummary() {
        return summary;
    }

    public String getRecommendedApprovalType() {
        return recommendedApprovalType;
    }

    public String getRecommendationReason() {
        return recommendationReason;
    }

    /** 统一空值与空白校验，避免来源为空导致事件无法追踪。 */
    private static String requireText(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
