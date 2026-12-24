package com.meepio.middleware.aegis.id.admin.reportexport;

/**
 * 报表导出任务类型。
 *
 * <p>类型决定 CSV 的列结构、数据来源和校验规则。导出任务只允许读取
 * 已持久化的观测或审计数据，不能触发新的发号、对账或槽状态变更。</p>
 */
public enum ReportExportType {

    /**
     * 导出生产观测报表快照。
     *
     * <p>每次任务执行时会重新聚合一次 {@link com.meepio.middleware.aegis.id.admin.observation.ObservationReportService}
     * 的只读视图。它不是历史快照的再导出，因此任务执行时间会体现在报表
     * 的 generatedAt 字段中。</p>
     */
    OBSERVATION,

    /**
     * 导出业务 ID 抽样对账报告摘要列表。
     *
     * <p>适合审计人员批量带走最近多份报告的健康度统计。差异明细不进入
     * 该导出，避免把大 JSON / 大 CSV 混在同一个任务里。</p>
     */
    BUSINESS_SUMMARY,

    /**
     * 导出单个业务 ID 抽样对账报告的差异明细。
     *
     * <p>必须携带 targetReportId。该任务用于事故复盘时提供可追溯的完整
     * 差异列表；报告不存在时任务会以 FAILED 终态结束并保留错误信息。</p>
     */
    BUSINESS_DETAIL
}
