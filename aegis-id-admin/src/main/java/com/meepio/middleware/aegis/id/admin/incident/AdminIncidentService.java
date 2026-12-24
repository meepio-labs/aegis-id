package com.meepio.middleware.aegis.id.admin.incident;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReport;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 管理事件服务。
 *
 * <p>核心职责：</p>
 * <ol>
 *   <li>把 CRITICAL 对账报告转换为 P0 管理事件；</li>
 *   <li>使用来源指纹保证同一份报告重放时幂等；</li>
 *   <li>给出恢复审批建议，但不自动创建或消费审批单；</li>
 *   <li>在事件已落库后尽力联动外部工单；</li>
 *   <li>提供 OPEN -> PROCESSING -> CLOSED 的最小状态机。</li>
 * </ol>
 *
 * <p>安全边界：事件服务不是恢复动作执行器。即使推荐动作是
 * PROMOTE_DB_ONLY，也必须由人工完成入口隔离确认、创建审批单并执行
 * DB 权威条件更新。</p>
 */
public final class AdminIncidentService {

    /** 当前唯一自动事件来源：定时对账 CRITICAL。 */
    public static final String SOURCE_RECONCILIATION = "RECONCILIATION";

    /** DB 权威自身异常时的建议；不能直接恢复或提升，必须先修复 DB 数据。 */
    public static final String RECOMMEND_MANUAL_REVIEW = "MANUAL_REVIEW";

    /** Redis 执行态不可信时的建议；必须先完成入口隔离再走 DB_ONLY 审批。 */
    public static final String RECOMMEND_PROMOTE_DB_ONLY = "PROMOTE_DB_ONLY";

    /** 未见 DB / Redis 权威破坏时的建议；仍需人工确认后走恢复审批。 */
    public static final String RECOMMEND_RESUME_SLOT = "RESUME_SLOT";

    /** 工单错误信息长度，与 DDL 的 VARCHAR(512) 保持一致。 */
    private static final int MAX_TICKET_ERROR_LENGTH = 512;

    /** 事件存储。 */
    private final AdminIncidentStore store;

    /** 可选外部工单发布器；null 表示当前部署未配置工单联动。 */
    private final AdminIncidentTicketPublisher ticketPublisher;

    public AdminIncidentService(AdminIncidentStore store) {
        this(store, null);
    }

    public AdminIncidentService(AdminIncidentStore store,
                                AdminIncidentTicketPublisher ticketPublisher) {
        if (store == null) {
            throw new IllegalArgumentException("incident store must not be null");
        }
        this.store = store;
        this.ticketPublisher = ticketPublisher;
    }

    /**
     * 从 CRITICAL 对账报告创建 P0 事件。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>校验报告存在 CRITICAL，否则拒绝调用；</li>
     *   <li>计算 scene + slot + checkedAt 的 SHA-256 来源指纹；</li>
     *   <li>按指纹查询已有事件，命中则直接进入工单补发逻辑；</li>
     *   <li>提取 CRITICAL code 并生成恢复建议；</li>
     *   <li>写入 OPEN 事件，来源指纹唯一冲突时读取已有结果；</li>
     *   <li>配置了发布器则尽力创建外部工单；发布失败时记录 FAILED。</li>
     * </ol>
     */
    public AdminIncidentRecord createFromCriticalReport(
            ReconciliationReport report) {
        return createFromCriticalReport(report, System.currentTimeMillis());
    }

    /**
     * 带当前时间参数的事件创建入口，便于测试和未来使用单调时钟。
     */
    public AdminIncidentRecord createFromCriticalReport(
            ReconciliationReport report, long nowMillis) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        if (!report.hasCritical()) {
            throw new IllegalArgumentException(
                    "incident requires CRITICAL reconciliation issues");
        }

        String fingerprint = sourceFingerprint(report);
        AdminIncidentRecord existing = store.getBySourceFingerprint(fingerprint);
        if (existing != null) {
            return publishTicketIfNeeded(existing, nowMillis);
        }

        List<String> criticalCodes = criticalCodes(report);
        Recommendation recommendation = recommend(criticalCodes);
        return create(new AdminIncidentCreationRequest(
                SOURCE_RECONCILIATION,
                fingerprint,
                report.getSceneId(),
                report.getSlotId(),
                AdminIncidentSeverity.P0,
                criticalCodes,
                "CRITICAL reconciliation on " + report.getSceneId()
                        + "/" + report.getSlotId(),
                buildSummary(report, criticalCodes),
                recommendation.approvalType,
                recommendation.reason), nowMillis);
    }

    /**
     * 按通用请求创建管理事件。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>请求对象在构造时完成基础字段校验；</li>
     *   <li>按 sourceFingerprint 查询既有事件，命中则复用 eventId；</li>
     *   <li>生成新的 eventId 并写入 OPEN 事件；</li>
     *   <li>唯一键冲突说明另一个控制面实例已经创建，读取既有事件；</li>
     *   <li>若已配置外部工单发布器，则尽力补发工单并回写联动状态。</li>
     * </ol>
     *
     * <p>观测告警使用该方法时，调用方必须先完成阈值判断并生成稳定指纹；
     * 事件服务只保证幂等创建，不重复实现告警规则。</p>
     */
    public AdminIncidentRecord create(AdminIncidentCreationRequest request) {
        return create(request, System.currentTimeMillis());
    }

    /** 带当前时间参数的通用创建入口，便于测试和调度器使用受控时间。 */
    public AdminIncidentRecord create(AdminIncidentCreationRequest request,
                                      long nowMillis) {
        if (request == null) {
            throw new IllegalArgumentException("incident request must not be null");
        }
        AdminIncidentRecord existing =
                store.getBySourceFingerprint(request.getSourceFingerprint());
        if (existing != null) {
            return publishTicketIfNeeded(existing, nowMillis);
        }

        AdminIncidentRecord record = new AdminIncidentRecord(
                UUID.randomUUID().toString(),
                request.getSourceType(),
                request.getSourceFingerprint(),
                request.getSceneId(),
                request.getSlotId(),
                request.getSeverity(),
                request.getCriticalCodes(),
                AdminIncidentStatus.OPEN,
                request.getTitle(),
                request.getSummary(),
                request.getRecommendedApprovalType(),
                request.getRecommendationReason(),
                null,
                null,
                AdminIncidentTicketStatus.NONE,
                null,
                nowMillis,
                nowMillis);

        if (!store.insert(record)) {
            // 并发控制面实例可能已经插入同一来源指纹。这里不能报错重试，
            // 必须读取既有事件并复用它的 eventId / 工单状态。
            AdminIncidentRecord concurrent = store.getBySourceFingerprint(
                    request.getSourceFingerprint());
            if (concurrent == null) {
                throw new IllegalStateException(
                        "incident insert failed and source fingerprint disappeared");
            }
            return publishTicketIfNeeded(concurrent, nowMillis);
        }
        return publishTicketIfNeeded(record, nowMillis);
    }

    /** 查询单个事件；不存在时返回 null，由控制层转换 404。 */
    public AdminIncidentRecord get(String eventId) {
        return store.get(eventId);
    }

    /** 条件查询事件列表。 */
    public List<AdminIncidentRecord> list(AdminIncidentQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException("incident query limit must be positive");
        }
        return store.list(query);
    }

    /**
     * 值班接手事件：OPEN -> PROCESSING。
     *
     * <p>接手不代表完成恢复，只表示该事件已有明确处理人。事件模型当前不
     * 保存处理人字段，操作人由控制面审计记录；后续接入 SSO 后可在 UI 中
     * 从审计时间线还原处理人。</p>
     */
    public AdminIncidentRecord acknowledge(String eventId, long nowMillis) {
        return updateStatus(eventId, AdminIncidentStatus.OPEN,
                AdminIncidentStatus.PROCESSING, nowMillis);
    }

    /**
     * 关闭事件：OPEN / PROCESSING -> CLOSED。
     *
     * <p>关闭事件不自动恢复槽状态，也不代表重复 ID 补偿已经完成。调用方
     * 必须在 reason 中说明根因、恢复动作和业务侧处理结论。</p>
     */
    public AdminIncidentRecord close(String eventId, long nowMillis) {
        AdminIncidentRecord current = requireRecord(eventId);
        if (current.getStatus() == AdminIncidentStatus.CLOSED) {
            throw new IllegalStateException("incident is already closed");
        }
        if (!store.updateStatus(eventId, current.getStatus(),
                AdminIncidentStatus.CLOSED, nowMillis)) {
            throw new IllegalStateException(
                    "incident state changed concurrently while closing");
        }
        return requireRecord(eventId);
    }

    /**
     * 工单补发逻辑。
     *
     * <p>事件落库优先，工单联动其次。已 LINKED 的事件不重复发布；
     * NONE / FAILED 且存在发布器时会再次尝试，用于发布器瞬时故障后的
     * 自动恢复。</p>
     */
    private AdminIncidentRecord publishTicketIfNeeded(
            AdminIncidentRecord record, long nowMillis) {
        if (ticketPublisher == null
                || record.getTicketStatus() == AdminIncidentTicketStatus.LINKED) {
            return record;
        }
        if (record.getStatus() == AdminIncidentStatus.CLOSED) {
            // 事件关闭后不再修改证据快照。工单未联动的历史事实保留为
            // NONE / FAILED，避免事后关闭动作改变事件创建时的证据链。
            return record;
        }
        try {
            AdminIncidentTicket ticket = ticketPublisher.publish(record);
            if (ticket == null) {
                throw new IllegalStateException(
                        "incident ticket publisher returned null ticket");
            }
            if (!store.attachTicket(record.getEventId(), ticket.getTicketId(),
                    ticket.getTicketUrl(), AdminIncidentTicketStatus.LINKED,
                    null, nowMillis)) {
                throw new IllegalStateException(
                        "incident disappeared while linking ticket");
            }
            return requireRecord(record.getEventId());
        } catch (RuntimeException ex) {
            String error = truncate(ex.getMessage() == null
                    ? ex.getClass().getName() : ex.getMessage());
            if (!store.attachTicket(record.getEventId(), null, null,
                    AdminIncidentTicketStatus.FAILED, error, nowMillis)) {
                // 事件本身已经存在，但工单失败状态无法写回。这里抛出底层
                // 存储异常，下一轮重放会再次尝试发布工单。
                throw ex;
            }
            return requireRecord(record.getEventId());
        }
    }

    private AdminIncidentRecord updateStatus(String eventId,
            AdminIncidentStatus expected,
            AdminIncidentStatus target,
            long nowMillis) {
        AdminIncidentRecord current = requireRecord(eventId);
        if (current.getStatus() != expected) {
            throw new IllegalStateException(
                    "incident is not " + expected + ": " + current.getStatus());
        }
        if (!store.updateStatus(eventId, expected, target, nowMillis)) {
            throw new IllegalStateException(
                    "incident state changed concurrently");
        }
        return requireRecord(eventId);
    }

    private AdminIncidentRecord requireRecord(String eventId) {
        if (eventId == null || eventId.trim().isEmpty()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        AdminIncidentRecord record = store.get(eventId);
        if (record == null) {
            throw new AegisIdException("incident not found: " + eventId);
        }
        return record;
    }

    /**
     * 生成来源指纹。
     *
     * <p>ReconciliationReport 当前没有 reportId，监听器收到报告时执行记录
     * 尚未生成。这里使用 scene + slot + checkedAt 构造 SHA-256，能在同一
     * 进程重放或监听器重试时保持稳定。</p>
     */
    private static String sourceFingerprint(ReconciliationReport report) {
        String source = SOURCE_RECONCILIATION + "|" + report.getSceneId()
                + "|" + report.getSlotId() + "|" + report.getCheckedAtMillis();
        return sha256(source);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) {
                int unsigned = item & 0xff;
                builder.append(Character.forDigit(unsigned >>> 4, 16));
                builder.append(Character.forDigit(unsigned & 0x0f, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            // JDK 必须提供 SHA-256；缺失属于运行环境损坏，不应被降级处理。
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }

    private static List<String> criticalCodes(ReconciliationReport report) {
        Set<String> codes = new LinkedHashSet<String>();
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getSeverity() == ReconciliationSeverity.CRITICAL
                    && issue.getCode() != null
                    && !issue.getCode().trim().isEmpty()) {
                codes.add(issue.getCode());
            }
        }
        if (codes.isEmpty()) {
            throw new IllegalStateException(
                    "CRITICAL report has no usable issue code");
        }
        return new ArrayList<String>(codes);
    }

    /**
     * 生成恢复建议。
     *
     * <p>优先级：</p>
     * <ol>
     *   <li>出现 DB_*：DB 权威本身异常，任何自动恢复都不可信，推荐人工修复；</li>
     *   <li>出现 REDIS_*：Redis 执行态可能回退或越界，推荐 DB_ONLY 新代次；</li>
     *   <li>其他 CRITICAL：推荐人工确认后恢复槽。</li>
     * </ol>
     */
    private static Recommendation recommend(List<String> criticalCodes) {
        for (String code : criticalCodes) {
            if (code != null && code.startsWith("DB_")) {
                return new Recommendation(RECOMMEND_MANUAL_REVIEW,
                        "DB authority invariant is broken; repair and audit DB data "
                                + "before any resume or epoch promotion");
            }
        }
        for (String code : criticalCodes) {
            if (code != null && code.startsWith("REDIS_")) {
                return new Recommendation(RECOMMEND_PROMOTE_DB_ONLY,
                        "Redis execution state is suspect; isolate the old allocate "
                                + "entry, then promote a new epoch to DB_ONLY and "
                                + "abandon uncertain tails");
            }
        }
        return new Recommendation(RECOMMEND_RESUME_SLOT,
                "No DB or Redis authority damage is detected; verify the CRITICAL "
                        + "report and repair the root cause before resuming");
    }

    private static String buildSummary(ReconciliationReport report,
                                       List<String> criticalCodes) {
        int warnCount = 0;
        int criticalCount = 0;
        for (ReconciliationIssue issue : report.getIssues()) {
            if (issue.getSeverity() == ReconciliationSeverity.CRITICAL) {
                criticalCount++;
            } else if (issue.getSeverity() == ReconciliationSeverity.WARN) {
                warnCount++;
            }
        }
        return "CRITICAL reconciliation found " + criticalCount
                + " critical and " + warnCount + " warn issues; codes="
                + criticalCodes + ", checkedAt=" + report.getCheckedAtMillis();
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() <= MAX_TICKET_ERROR_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_TICKET_ERROR_LENGTH);
    }

    /** 内部恢复建议值对象。 */
    private static final class Recommendation {
        private final String approvalType;
        private final String reason;

        private Recommendation(String approvalType, String reason) {
            this.approvalType = approvalType;
            this.reason = reason;
        }
    }
}
