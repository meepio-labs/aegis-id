package com.meepio.middleware.aegis.id.admin.incident;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * CRITICAL 对账结果的自动事件监听器。
 *
 * <p>它与 {@code CriticalReconciliationFreezeListener} 是并列能力：
 * 冻结负责停止新发号，事件负责留下可检索的 P0 记录、恢复建议和工单链接。
 * 两个监听器由 Composite 顺序执行，任何一个失败都不会阻断另一个监听器。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>收到报告并确认存在 CRITICAL；</li>
 *   <li>尽力写入 INCIDENT_CREATE 的 SUBMITTED 审计；</li>
 *   <li>调用事件服务按来源指纹幂等创建 P0 事件；</li>
 *   <li>事件服务会生成恢复审批建议并尽力联动外部工单；</li>
 *   <li>写入 SUCCESS 审计；失败时写 FAILED 审计并抛出。</li>
 * </ol>
 *
 * <p>审计 SUBMITTED 失败不阻断事件创建，因为事件表本身就是更强的结构化
 * 证据；但审计异常不会吞掉，事件创建完成后会重新抛出，让指标和告警层
 * 继续看到控制面证据链异常。</p>
 */
public final class CriticalReconciliationIncidentListener
        implements ReconciliationAlertListener {

    /** 系统操作者，用于区分平台自动化和人类管理员。 */
    public static final String OPERATOR = "aegis-id-reconciler";

    /** 系统身份来源。 */
    public static final String PRINCIPAL_SOURCE = "SYSTEM_AUTO";

    /** 稳定审计操作类型。 */
    public static final String OPERATION_TYPE = "INCIDENT_CREATE";

    /** 与审计表 reason 长度保持一致。 */
    private static final int MAX_REASON_LENGTH = 512;

    /** 管理事件服务。 */
    private final AdminIncidentService incidentService;

    /** 管理审计记录器。 */
    private final AdminAuditRecorder auditRecorder;

    public CriticalReconciliationIncidentListener(
            AdminIncidentService incidentService,
            AdminAuditRecorder auditRecorder) {
        if (incidentService == null) {
            throw new IllegalArgumentException("incidentService must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException("auditRecorder must not be null");
        }
        this.incidentService = incidentService;
        this.auditRecorder = auditRecorder;
    }

    @Override
    public void onReport(ReconciliationReport report) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        if (!report.hasCritical()) {
            // 事件中心只登记 P0 / P1；普通 INFO / WARN 由对账报告和告警
            // 系统承接，避免事件列表被低风险观测噪声淹没。
            return;
        }

        AdminAuditRecord submitted = new AdminAuditRecord(
                UUID.randomUUID().toString(), OPERATION_TYPE,
                report.getSceneId(), Integer.valueOf(report.getSlotId()),
                OPERATOR, PRINCIPAL_SOURCE, buildReason(report),
                AdminAuditStatus.SUBMITTED, System.currentTimeMillis(), null);

        // Step 1：SUBMITTED 审计尽力而为。事件创建本身必须先发生，否则
        // 审计系统短暂故障会导致 P0 证据丢失。
        RuntimeException submittedAuditFailure = tryRecordSubmitted(submitted);

        // Step 2：创建幂等事件。这里可能返回已有事件，也可能记录工单 FAILED；
        // 这些都不是失败状态，只有事件存储异常才进入失败分支。
        AdminIncidentRecord incident;
        try {
            incident = incidentService.createFromCriticalReport(report,
                    System.currentTimeMillis());
        } catch (RuntimeException incidentEx) {
            recordTerminalQuietly(submitted, AdminAuditStatus.FAILED,
                    incidentEx.getMessage(), incidentEx);
            if (submittedAuditFailure != null) {
                incidentEx.addSuppressed(submittedAuditFailure);
            }
            throw incidentEx;
        }

        // Step 3：写终态审计。事件已经存在时不能因为审计失败把它回滚。
        try {
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.SUCCESS,
                    System.currentTimeMillis(),
                    "incident " + incident.getEventId() + " ready"));
        } catch (RuntimeException auditEx) {
            if (submittedAuditFailure != null) {
                auditEx.addSuppressed(submittedAuditFailure);
            }
            throw auditEx;
        }

        // Step 4：SUBMITTED 审计失败不能吞掉；事件已创建的事实由下一轮
        // 幂等键保护，控制面证据链异常仍需要被外部告警发现。
        if (submittedAuditFailure != null) {
            throw submittedAuditFailure;
        }
    }

    @Override
    public void onError(String sceneId, int slotId, RuntimeException error) {
        // 与自动冻结监听器保持一致：执行失败只是“无法证明健康”，不是
        // CRITICAL 差异。自动创建 P0 事件会把基础设施抖动放大成事件风暴。
    }

    private static String buildReason(ReconciliationReport report) {
        List<String> codes = new ArrayList<String>();
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getSeverity() == ReconciliationSeverity.CRITICAL
                    && issue.getCode() != null) {
                codes.add(issue.getCode());
            }
        }
        String reason = "Create P0 incident for CRITICAL reconciliation issues: "
                + codes;
        if (reason.length() <= MAX_REASON_LENGTH) {
            return reason;
        }
        return reason.substring(0, MAX_REASON_LENGTH);
    }

    private RuntimeException tryRecordSubmitted(AdminAuditRecord submitted) {
        try {
            auditRecorder.record(submitted);
            return null;
        } catch (RuntimeException auditEx) {
            return auditEx;
        }
    }

    private void recordTerminalQuietly(AdminAuditRecord record,
            AdminAuditStatus status, String message, RuntimeException cause) {
        try {
            auditRecorder.record(record.withStatus(status,
                    System.currentTimeMillis(), message));
        } catch (RuntimeException auditEx) {
            if (cause != null) {
                cause.addSuppressed(auditEx);
            }
        }
    }
}
