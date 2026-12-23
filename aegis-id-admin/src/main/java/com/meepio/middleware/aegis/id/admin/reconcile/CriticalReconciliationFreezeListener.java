package com.meepio.middleware.aegis.id.admin.reconcile;

import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationAlertListener;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * CRITICAL 对账结果的自动冻结监听器。
 *
 * <p>设计边界：</p>
 * <ul>
 *   <li>只处理定时对账产生的 {@link ReconciliationReport}；</li>
 *   <li>CRITICAL 表示怀疑 Redis 回退、区间重叠或幂等协议被破坏，唯一安全的
 *       自动动作是冻结该槽；</li>
 *   <li>冻结是止血动作，不需要审批；恢复 NORMAL 和提升 DB_ONLY 仍必须走
 *       人工审批与确认协议；</li>
 *   <li>对账执行失败不代表已经重复发号，可能是 DB / Redis 基础设施抖动，
 *       因此 {@link #onError} 不自动冻结，避免把基础设施故障放大成发号停止；</li>
 *   <li>槽已经是 FROZEN 时跳过动作，避免每轮对账都递增 version 和写入重复审计。</li>
 * </ul>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>收到报告后先判断是否存在 CRITICAL；没有则立即返回；</li>
 *   <li>查询 DB 权威槽状态，若已经 FROZEN 则不再重复冻结；</li>
 *   <li>尝试写入 AUTO_FREEZE_SLOT 的 SUBMITTED 审计，operator 固定为系统主体；
 *       审计失败不阻断冻结，因为 CRITICAL 止血优先于证据写入；</li>
 *   <li>调用 {@link AegisIdService#freezeSlot} 停止该槽授权和补段；</li>
 *   <li>写入 SUCCESS 审计；失败时写入 FAILED 审计并原样抛出异常。</li>
 * </ol>
 */
public final class CriticalReconciliationFreezeListener
        implements ReconciliationAlertListener {

    /** 写入审计的系统操作者，表明该动作来自平台自动对账，而不是人类管理员。 */
    public static final String OPERATOR = "aegis-id-reconciler";

    /** 审计身份来源，便于区分系统自动化、本地 Token 和公司 SSO。 */
    public static final String PRINCIPAL_SOURCE = "SYSTEM_AUTO";

    /** 稳定审计操作类型，供审计查询、报表和告警去重使用。 */
    public static final String OPERATION_TYPE = "AUTO_FREEZE_SLOT";

    /** 与 id_admin_audit_record.reason 的 VARCHAR(512) 上限保持一致。 */
    private static final int MAX_REASON_LENGTH = 512;

    /** 数据面服务，用于读取权威槽状态和执行冻结。 */
    private final AegisIdService service;

    /** 控制面审计记录器，自动状态变更必须留下可检索证据。 */
    private final AdminAuditRecorder auditRecorder;

    public CriticalReconciliationFreezeListener(AegisIdService service,
                                                AdminAuditRecorder auditRecorder) {
        if (service == null) {
            throw new IllegalArgumentException("service must not be null");
        }
        if (auditRecorder == null) {
            throw new IllegalArgumentException("auditRecorder must not be null");
        }
        this.service = service;
        this.auditRecorder = auditRecorder;
    }

    @Override
    public void onReport(ReconciliationReport report) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        if (!report.hasCritical()) {
            // INFO / WARN 只进入报告、告警和人工处理流程；自动冻结只响应
            // 可能破坏唯一性的 CRITICAL 差异。
            return;
        }

        // Step 1：读取 DB 权威状态。这里不能读 Redis，因为 CRITICAL 本身可能
        // 就是 Redis 状态回退；冻结决策必须建立在权威层。
        SlotState state;
        try {
            state = service.getSlotState(report.getSceneId(), report.getSlotId());
        } catch (RuntimeException ex) {
            // 连权威状态都读不到时不能猜测槽已经冻结。写失败审计并抛出，
            // 让外部告警继续升级；不要把“读取失败”伪装成“已处理”。
            recordSingleFailedAudit(report, ex);
            throw ex;
        }
        if (state != null && state.getRuntimeState() == SlotRuntimeState.FROZEN) {
            // 槽已停发。重复 freezeSlot 不是幂等动作，会继续递增 version，
            // 因此这里必须显式跳过。
            return;
        }

        // Step 2：先尝试写 SUBMITTED，再执行动作，保证进程崩溃时至少留下未终态证据。
        // 注意：SUBMITTED 审计失败不能阻断 freezeSlot。CRITICAL 表示可能已经
        // 出现重复风险，安全止血优先于控制面证据写入；审计异常会被保留并在
        // 动作结束后抛出，避免系统静默丢失审计故障。
        String operationId = UUID.randomUUID().toString();
        AdminAuditRecord submitted = new AdminAuditRecord(
                operationId, OPERATION_TYPE, report.getSceneId(),
                Integer.valueOf(report.getSlotId()), OPERATOR, PRINCIPAL_SOURCE,
                buildReason(report), AdminAuditStatus.SUBMITTED,
                System.currentTimeMillis(), null);
        RuntimeException submittedAuditFailure = tryRecordSubmitted(submitted);

        // Step 3：执行安全止血。冻结只停止新的授权和补段；已合法拆到 JVM
        // 的存量是否继续消费由服务实现和运行策略决定，不在监听器里猜。
        try {
            service.freezeSlot(report.getSceneId(), report.getSlotId());
        } catch (RuntimeException freezeEx) {
            boolean terminalAuditRecorded = recordTerminalQuietly(submitted,
                    AdminAuditStatus.FAILED,
                    freezeEx.getMessage(), freezeEx);
            // 终态审计失败时，recordTerminalQuietly 已经把审计异常挂到
            // freezeEx；只有终态审计补写成功时，才需要单独保留 SUBMITTED
            // 阶段的失败，避免同一个审计故障被重复 suppressed 两次。
            if (submittedAuditFailure != null && terminalAuditRecorded) {
                freezeEx.addSuppressed(submittedAuditFailure);
            }
            // 抛回给 Composite 监听器 / 对账 Job，让指标和外部告警仍能发现
            // “CRITICAL 已发现但自动冻结失败”。
            throw freezeEx;
        }

        // Step 4：动作成功后补写终态审计。这里单独捕获：如果冻结已经成功，
        // 不能因为终态审计写入失败而把动作误标为 FAILED。
        try {
            auditRecorder.record(submitted.withStatus(AdminAuditStatus.SUCCESS,
                    System.currentTimeMillis(), null));
        } catch (RuntimeException auditEx) {
            if (submittedAuditFailure != null) {
                auditEx.addSuppressed(submittedAuditFailure);
            }
            throw auditEx;
        }

        // 冻结已经成功时，SUBMITTED 审计失败不能被吞掉。这里抛出原始审计异常，
        // 让对账 Job / Composite 监听器记录控制面证据链路异常；但调用方应把
        // “槽已冻结”视为既成事实，下一轮对账会因 FROZEN 跳过重复动作。
        if (submittedAuditFailure != null) {
            throw submittedAuditFailure;
        }
    }

    @Override
    public void onError(String sceneId, int slotId, RuntimeException error) {
        // 刻意 no-op：执行失败只是“无法证明健康”，不等于“已经重复”。
        // 自动冻结会造成业务停发，应交由告警系统判断是否需要人工执行。
    }

    /**
     * 构建审计原因。
     *
     * <p>只记录 CRITICAL 差异 code，不拼入完整 message / observed：
     * 一方面避免超过 512 字符，另一方面避免把业务样本或内部边界值写入审计表。</p>
     */
    private String buildReason(ReconciliationReport report) {
        List<String> codes = new ArrayList<String>();
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getSeverity() == ReconciliationSeverity.CRITICAL
                    && issue.getCode() != null) {
                codes.add(issue.getCode());
            }
        }
        String reason = "Auto freeze triggered by CRITICAL reconciliation issues: "
                + codes;
        if (reason.length() <= MAX_REASON_LENGTH) {
            return reason;
        }
        return reason.substring(0, MAX_REASON_LENGTH);
    }

    /**
     * 尽力写入 SUBMITTED 审计。
     *
     * <p>审计器失败时不能停止安全止血，因此这里返回异常而不是直接抛出。
     * 后续路径会把该异常挂到 freezeSlot 失败的 suppressed 异常，或在冻结
     * 成功后重新抛出，保证审计故障仍然可被告警系统发现。</p>
     *
     * @param submitted 待写入的 SUBMITTED 审计快照
     * @return 审计器抛出的 RuntimeException；写入成功时返回 null
     */
    private RuntimeException tryRecordSubmitted(AdminAuditRecord submitted) {
        try {
            auditRecorder.record(submitted);
            return null;
        } catch (RuntimeException auditEx) {
            return auditEx;
        }
    }

    /**
     * 状态读取失败时尚未形成 SUBMITTED / 终态的完整链路，直接写一条 FAILED
     * 快照。若审计器也失败，则把审计异常挂到原始异常上，不掩盖更重要的读取失败。
     */
    private void recordSingleFailedAudit(ReconciliationReport report,
            RuntimeException cause) {
        AdminAuditRecord failed = new AdminAuditRecord(
                UUID.randomUUID().toString(), OPERATION_TYPE,
                report.getSceneId(), Integer.valueOf(report.getSlotId()),
                OPERATOR, PRINCIPAL_SOURCE, buildReason(report),
                AdminAuditStatus.FAILED, System.currentTimeMillis(),
                cause.getMessage());
        recordTerminalQuietly(failed, AdminAuditStatus.FAILED,
                cause.getMessage(), cause);
    }

    /**
     * 尽力写终态审计。
     *
     * <p>这个方法不能抛出新异常覆盖原始失败。若审计器本身不可用，会把审计异常
     * addSuppressed，至少让日志和调用栈中同时出现两类故障证据。</p>
     *
     * @return true 表示终态审计写入成功；false 表示审计器失败
     */
    private boolean recordTerminalQuietly(AdminAuditRecord record,
            AdminAuditStatus status, String message, RuntimeException cause) {
        try {
            auditRecorder.record(record.withStatus(status,
                    System.currentTimeMillis(), message));
            return true;
        } catch (RuntimeException auditEx) {
            // 静默失败在这里是有限度的：不改变控制流，但保留 suppressed evidence。
            if (cause != null) {
                cause.addSuppressed(auditEx);
            }
            return false;
        }
    }
}
