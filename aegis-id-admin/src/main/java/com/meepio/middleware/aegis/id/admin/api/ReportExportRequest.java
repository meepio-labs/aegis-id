package com.meepio.middleware.aegis.id.admin.api;

import com.meepio.middleware.aegis.id.admin.reportexport.ReportExportType;

/**
 * 提交报表导出任务请求。
 *
 * <p>导出是读取型高危动作：任务会留下请求人、原因和导出范围，成功内容
 * 可能在留存期内被反复下载。因此 reason 必填，请求人只能由服务端认证
 * 得出，不能复用请求体中的废弃 operator 字段。</p>
 */
public final class ReportExportRequest extends AdminOperationRequest {

    /** 导出类型，必填。 */
    private ReportExportType type;

    /** 可选场景过滤；空白会被视为不过滤。 */
    private String sceneId;

    /** BUSINESS_DETAIL 的目标报告 ID；其他类型必须为空。 */
    private String targetReportId;

    /** 历史或聚合条数上限，默认 100，范围 1～1000。 */
    private int historyLimit = 100;

    /**
     * 校验导出请求。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>先校验 reason，保证每个任务都有可追溯原因；</li>
     *   <li>再校验类型与历史窗口，防止控制台触发全量扫描；</li>
     *   <li>最后校验 targetReportId 的类型匹配关系，避免把“导出列表”
     *       误解释为“导出某个报告明细”。</li>
     * </ol>
     */
    public void validate() {
        requireReason();
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (historyLimit <= 0 || historyLimit > 1000) {
            throw new IllegalArgumentException(
                    "historyLimit must be between 1 and 1000");
        }
        if (type == ReportExportType.BUSINESS_DETAIL) {
            if (isBlank(targetReportId)) {
                throw new IllegalArgumentException(
                        "targetReportId is required for BUSINESS_DETAIL");
            }
        } else if (targetReportId != null
                && !targetReportId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "targetReportId is only allowed for BUSINESS_DETAIL");
        }
    }

    /** 归一化场景：空白返回 null，统一表示全部场景。 */
    public String normalizedSceneId() {
        if (sceneId == null) {
            return null;
        }
        String normalized = sceneId.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    /** 归一化目标报告 ID：空白返回 null。 */
    public String normalizedTargetReportId() {
        if (targetReportId == null) {
            return null;
        }
        String normalized = targetReportId.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    public ReportExportType getType() {
        return type;
    }

    public void setType(ReportExportType type) {
        this.type = type;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public String getTargetReportId() {
        return targetReportId;
    }

    public void setTargetReportId(String targetReportId) {
        this.targetReportId = targetReportId;
    }

    public int getHistoryLimit() {
        return historyLimit;
    }

    public void setHistoryLimit(int historyLimit) {
        this.historyLimit = historyLimit;
    }
}
