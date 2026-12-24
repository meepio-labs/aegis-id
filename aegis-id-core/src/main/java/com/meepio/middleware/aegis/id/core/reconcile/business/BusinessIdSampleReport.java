package com.meepio.middleware.aegis.id.core.reconcile.business;

import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;

import java.util.Collections;
import java.util.List;
import java.util.ArrayList;

/**
 * 业务 ID 采样对账报告。
 *
 * <p>报告描述“业务侧实际保存的 ID”与“平台授权 / 拆段 / 严格序列观测”
 * 的差异。它不是权威状态，也不能用于回收号码；发现 CRITICAL 后应进入
 * 人工审计或冻结流程。</p>
 */
public final class BusinessIdSampleReport {
    /** 业务抽样对账报告 ID，全局唯一，用于历史查询和审计关联。 */
    private final String reportId;

    /** 被对账的场景 ID。 */
    private final String sceneId;

    /** 场景模式，决定本次采用的校验链路。 */
    private final IdMode mode;

    /** 样本来源名称，来自 BusinessIdSampleReader.sourceName()。 */
    private final String sourceName;

    /** 本次实际参与校验的样本数量。 */
    private final int sampleCount;

    /** 报告生成时间，毫秒时间戳。 */
    private final long checkedAtMillis;

    /** 结构化差异列表，顺序与样本处理顺序保持一致。 */
    private final List<ReconciliationIssue> issues;

    public BusinessIdSampleReport(String reportId, String sceneId, IdMode mode,
                                  String sourceName,
                                  int sampleCount, long checkedAtMillis,
                                  List<ReconciliationIssue> issues) {
        this.reportId = reportId;
        this.sceneId = sceneId;
        this.mode = mode;
        this.sourceName = sourceName;
        this.sampleCount = sampleCount;
        this.checkedAtMillis = checkedAtMillis;
        this.issues = Collections.unmodifiableList(
                new ArrayList<ReconciliationIssue>(issues));
    }

    public String getReportId() {
        return reportId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public IdMode getMode() {
        return mode;
    }

    public String getSourceName() {
        return sourceName;
    }

    public int getSampleCount() {
        return sampleCount;
    }

    public long getCheckedAtMillis() {
        return checkedAtMillis;
    }

    public List<ReconciliationIssue> getIssues() {
        return issues;
    }

    /** 差异总数，用于列表页摘要和持久化表的快速统计。 */
    public int getIssueCount() {
        return issues.size();
    }

    /** INFO 差异数量，表示说明性观测，不影响健康判定。 */
    public int getInfoCount() {
        return countSeverity(ReconciliationSeverity.INFO);
    }

    /** WARN 差异数量，表示需要关注但不一定立即止损。 */
    public int getWarnCount() {
        return countSeverity(ReconciliationSeverity.WARN);
    }

    /** CRITICAL 差异数量，表示疑似重复、越界或状态不可解释。 */
    public int getCriticalCount() {
        return countSeverity(ReconciliationSeverity.CRITICAL);
    }

    private int countSeverity(ReconciliationSeverity target) {
        int count = 0;
        for (ReconciliationIssue issue : issues) {
            if (issue.getSeverity() == target) {
                count++;
            }
        }
        return count;
    }

    /** 无 WARN / CRITICAL 时返回 true；INFO 不影响健康判定。 */
    public boolean isHealthy() {
        for (ReconciliationIssue issue : issues) {
            if (issue.getSeverity() != ReconciliationSeverity.INFO) {
                return false;
            }
        }
        return true;
    }

    /** 是否存在 CRITICAL，用于提示值班立即进入审计或止血流程。 */
    public boolean hasCritical() {
        for (ReconciliationIssue issue : issues) {
            if (issue.getSeverity() == ReconciliationSeverity.CRITICAL) {
                return true;
            }
        }
        return false;
    }

    /**
     * 是否存在 CRITICAL 的 JSON 序列化别名。
     *
     * <p>Jackson 对布尔字段的标准发现规则是 {@code isXxx()} / {@code getXxx()}；
     * {@code hasCritical()} 虽然语义清晰，但默认不会出现在 JSON 中。这里提供
     * {@code isCritical()}，保证管理 API 返回稳定字段 {@code critical=true/false}。</p>
     */
    public boolean isCritical() {
        return hasCritical();
    }
}
