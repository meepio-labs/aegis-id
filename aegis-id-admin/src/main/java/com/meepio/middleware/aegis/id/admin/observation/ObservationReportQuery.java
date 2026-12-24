package com.meepio.middleware.aegis.id.admin.observation;

/**
 * 生产观测报表查询条件。
 *
 * <p>报表是控制面的只读聚合视图，不参与任何发号决策。查询对象只允许
 * 场景过滤和证据历史窗口，避免一次请求演变成全量 DB / Redis 扫描。</p>
 */
public final class ObservationReportQuery {

    /**
     * 可选场景过滤。
     *
     * <p>null 表示聚合所有场景。空白输入会在 {@link #validate()} 中归一化
     * 为 null，防止“空字符串”和“未过滤”在存储层产生不同解释。</p>
     */
    private final String sceneId;

    /**
     * 每类证据最多读取的记录数。
     *
     * <p>该值只限制对账报告、故障切换会话和恢复会话的历史窗口。控制层
     * 必须限制在 1～1000；更大的窗口应由离线报表或审计平台处理。</p>
     */
    private final int historyLimit;

    public ObservationReportQuery(String sceneId, int historyLimit) {
        this.sceneId = normalizeSceneId(sceneId);
        this.historyLimit = historyLimit;
        validate();
    }

    /**
     * 校验查询条件。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>historyLimit 必须在 [1,1000]，防止管理后台拖垮存储层；</li>
     *   <li>sceneId 已经在构造时归一化，这里只保留防御性校验。</li>
     * </ol>
     */
    public void validate() {
        if (historyLimit <= 0 || historyLimit > 1000) {
            throw new IllegalArgumentException(
                    "historyLimit must be between 1 and 1000");
        }
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getHistoryLimit() {
        return historyLimit;
    }

    private static String normalizeSceneId(String sceneId) {
        if (sceneId == null) {
            return null;
        }
        String normalized = sceneId.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
