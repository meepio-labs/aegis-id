package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.Collections;
import java.util.List;

/**
 * 单个 scene + slot 的对账结果。
 *
 * <p>报告是不可变快照。healthy 只表示本次检查未发现 WARN / CRITICAL，
 * 不代表之后不会出现故障；对账不能替代 fencing 和业务唯一约束。</p>
 */
public final class ReconciliationReport {
    private final String sceneId;
    private final int slotId;
    private final long checkedAtMillis;
    private final List<ReconciliationIssue> issues;

    public ReconciliationReport(String sceneId, int slotId, long checkedAtMillis,
                                List<ReconciliationIssue> issues) {
        this.sceneId = sceneId;
        this.slotId = slotId;
        this.checkedAtMillis = checkedAtMillis;
        this.issues = Collections.unmodifiableList(issues);
    }

    public String getSceneId() {
        return sceneId;
    }

    public int getSlotId() {
        return slotId;
    }

    public long getCheckedAtMillis() {
        return checkedAtMillis;
    }

    public List<ReconciliationIssue> getIssues() {
        return issues;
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

    /** 是否包含 CRITICAL，用于决定是否建议立即冻结槽。 */
    public boolean hasCritical() {
        for (ReconciliationIssue issue : issues) {
            if (issue.getSeverity() == ReconciliationSeverity.CRITICAL) {
                return true;
            }
        }
        return false;
    }
}
