package com.meepio.middleware.aegis.id.admin.reportexport;

import com.meepio.middleware.aegis.id.admin.observation.ObservationReport;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportQuery;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReport;
import com.meepio.middleware.aegis.id.core.reconcile.business.BusinessIdSampleReportStore;

import java.util.List;

/**
 * 报表导出 CSV 生成器。
 *
 * <p>生成器是纯内存转换：只读取传入的报表对象并拼装 UTF-8 文本，不访问
 * 文件系统，也不把任务状态写回存储。异步执行、失败落库和下载协议由
 * {@link ReportExportService} 与控制器负责。</p>
 */
final class ReportExportCsvGenerator {

    /** 工具类禁止实例化。 */
    private ReportExportCsvGenerator() {
    }

    /**
     * 按任务类型生成 CSV。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>OBSERVATION：将五类观测明细压平到统一列结构；</li>
     *   <li>BUSINESS_SUMMARY：导出业务抽样报告摘要；</li>
     *   <li>BUSINESS_DETAIL：导出单报告差异明细，报告不存在时显式失败。</li>
     * </ol>
     *
     * @param task 已持久化并通过类型约束校验的任务
     * @param observationReportService 生产观测报表服务
     * @param businessReportStore 业务抽样报告存储
     * @return CSV 文本；行数计入返回对象
     */
    static ExportResult generate(ReportExportTask task,
            ObservationReportService observationReportService,
            BusinessIdSampleReportStore businessReportStore) {
        if (task == null || task.getType() == null) {
            throw new AegisIdException("export task and type must not be null");
        }
        switch (task.getType()) {
            case OBSERVATION:
                return observation(observationReportService, task);
            case BUSINESS_SUMMARY:
                return businessSummary(businessReportStore, task);
            case BUSINESS_DETAIL:
                return businessDetail(businessReportStore, task);
            default:
                throw new AegisIdException(
                        "unsupported report export type: " + task.getType());
        }
    }

    /**
     * 生成生产观测报表 CSV。
     *
     * <p>五类明细使用同一组列，便于审计平台一次导入。confirmed=false
     * 只表示风险或估算，不能解释为已确认重号。</p>
     */
    private static ExportResult observation(
            ObservationReportService service, ReportExportTask task) {
        if (service == null) {
            throw new AegisIdException(
                    "ObservationReportService is not configured");
        }
        ObservationReport report = service.report(
                new ObservationReportQuery(task.getSceneId(),
                        task.getHistoryLimit()),
                System.currentTimeMillis());
        StringBuilder csv = new StringBuilder();
        csv.append("section,scene_id,slot_id,severity,confirmed,code,message,")
                .append("observed,expected,timestamp_millis\n");
        int rows = 0;

        for (ObservationReport.DuplicateFinding finding
                : report.getDuplicates()) {
            appendRow(csv, "DUPLICATE", finding.getSceneId(),
                    String.valueOf(finding.getSlotId()), finding.getSeverity(),
                    Boolean.toString(finding.isConfirmed()),
                    finding.getIssueCode(), finding.getMessage(),
                    finding.getObserved(), finding.getExpected(),
                    String.valueOf(finding.getDetectedAtMillis()));
            rows++;
        }
        for (ObservationReport.SkipFinding finding : report.getSkips()) {
            appendRow(csv, "PERMANENT_SKIP", finding.getSceneId(),
                    String.valueOf(finding.getSlotId()), "WARN", "false",
                    "PERMANENT_SKIP_ESTIMATE",
                    "estimatedSkipped=" + finding.getEstimatedSkippedCount(),
                    "safeEnd=" + finding.getSafeAuthorizedEnd(),
                    "dbEnd=" + finding.getDbAuthorizedEnd(),
                    String.valueOf(finding.getPromotedAtMillis()));
            rows++;
        }
        for (ObservationReport.StallFinding finding : report.getStalls()) {
            appendRow(csv, "STALL", finding.getSceneId(),
                    String.valueOf(finding.getSlotId()), "WARN", "false",
                    "SLOT_STALLED", join(finding.getReasons()),
                    "runtimeState=" + finding.getRuntimeState(),
                    "notStalled",
                    finding.getLastReconciliationAtMillis() == null
                            ? "" : String.valueOf(
                                    finding.getLastReconciliationAtMillis()));
            rows++;
        }
        for (ObservationReport.RecoveryFinding finding
                : report.getRecoveries()) {
            appendRow(csv, "RECOVERY", finding.getSceneId(),
                    String.valueOf(finding.getSlotId()),
                    finding.isRecovered() ? "INFO" : "WARN",
                    Boolean.toString(finding.isTerminal()),
                    finding.getStatus(),
                    finding.getErrorMessage() == null ? "" : finding.getErrorMessage(),
                    "latencyMillis=" + finding.getLatencyMillis(),
                    "terminal=true",
                    String.valueOf(finding.getUpdatedAtMillis()));
            rows++;
        }
        for (ObservationReport.CapacityFinding finding
                : report.getCapacities()) {
            appendRow(csv, "CAPACITY", finding.getSceneId(),
                    String.valueOf(finding.getSlotId()), finding.getLevel(),
                    Boolean.toString(finding.isOverCapacity()),
                    "SLOT_CAPACITY", "usagePercent=" + finding.getUsagePercent(),
                    "used=" + finding.getUsedSequence(),
                    "level=" + finding.getLevel(), "");
            rows++;
        }
        return new ExportResult(csv.toString(), rows);
    }

    /** 生成业务抽样报告摘要 CSV。 */
    private static ExportResult businessSummary(
            BusinessIdSampleReportStore store, ReportExportTask task) {
        if (store == null) {
            throw new AegisIdException(
                    "BusinessIdSampleReportStore is not configured");
        }
        List<BusinessIdSampleReport> reports =
                store.list(task.getHistoryLimit(), task.getSceneId());
        StringBuilder csv = new StringBuilder();
        csv.append("report_id,scene_id,scene_mode,source_name,sample_count,")
                .append("issue_count,info_count,warn_count,critical_count,")
                .append("healthy,checked_at_millis\n");
        for (BusinessIdSampleReport report : reports) {
            appendRow(csv, report.getReportId(), report.getSceneId(),
                    report.getMode().name(), report.getSourceName(),
                    String.valueOf(report.getSampleCount()),
                    String.valueOf(report.getIssueCount()),
                    String.valueOf(report.getInfoCount()),
                    String.valueOf(report.getWarnCount()),
                    String.valueOf(report.getCriticalCount()),
                    Boolean.toString(report.isHealthy()),
                    String.valueOf(report.getCheckedAtMillis()));
        }
        return new ExportResult(csv.toString(), reports.size());
    }

    /** 生成单个业务抽样报告差异明细 CSV。 */
    private static ExportResult businessDetail(
            BusinessIdSampleReportStore store, ReportExportTask task) {
        if (store == null) {
            throw new AegisIdException(
                    "BusinessIdSampleReportStore is not configured");
        }
        if (task.getTargetReportId() == null
                || task.getTargetReportId().trim().isEmpty()) {
            throw new AegisIdException(
                    "targetReportId is required for BUSINESS_DETAIL export");
        }
        BusinessIdSampleReport report = store.get(task.getTargetReportId());
        if (report == null) {
            throw new AegisIdException(
                    "business reconciliation report not found: "
                            + task.getTargetReportId());
        }
        StringBuilder csv = new StringBuilder();
        csv.append("report_id,issue_seq,code,severity,message,expected,")
                .append("observed,checked_at_millis\n");
        int issueSeq = 0;
        for (ReconciliationIssue issue : report.getIssues()) {
            appendRow(csv, report.getReportId(), String.valueOf(issueSeq),
                    issue.getCode(), issue.getSeverity().name(),
                    issue.getMessage(), issue.getExpected(),
                    issue.getObserved(),
                    String.valueOf(report.getCheckedAtMillis()));
            issueSeq++;
        }
        return new ExportResult(csv.toString(), issueSeq);
    }

    /** 追加一行 CSV；所有单元格统一转义，null / 缺失值输出空字符串。 */
    private static void appendRow(StringBuilder csv, String... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                csv.append(',');
            }
            csv.append(escape(cells[i]));
        }
        csv.append('\n');
    }

    /**
     * CSV 单元格转义。
     *
     * <p>包含逗号、双引号、CR 或 LF 时使用 RFC 4180 引号包裹，并把内部
     * 双引号替换为两个双引号。这样报表原因和错误消息不会破坏列结构。</p>
     */
    static String escape(String value) {
        if (value == null) {
            return "";
        }
        boolean quote = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!quote) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    private static String join(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                builder.append(';');
            }
            builder.append(values.get(i));
        }
        return builder.toString();
    }

    /** CSV 内容与数据行数；行数不含表头，用于任务页面展示。 */
    static final class ExportResult {
        private final String content;
        private final int rowCount;

        private ExportResult(String content, int rowCount) {
            this.content = content;
            this.rowCount = rowCount;
        }

        String getContent() {
            return content;
        }

        int getRowCount() {
            return rowCount;
        }
    }
}
