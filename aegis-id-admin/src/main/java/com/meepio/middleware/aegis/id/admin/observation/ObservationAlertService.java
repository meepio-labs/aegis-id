package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentCreationRequest;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * 生产观测告警评估服务。
 *
 * <p>服务只把当前报表中的异常证据转换为管理事件，不冻结槽、不提升
 * epoch、不修改 Redis 状态。这样告警链路可以保持高频、幂等和可重放，
 * 真正的高危处置仍必须走事件详情、实时状态读取和审批流。</p>
 */
public final class ObservationAlertService {

    /** 观测告警来源类型；事件中心用该值与对账事件区分。 */
    public static final String SOURCE_OBSERVATION_ALERT = "OBSERVATION_ALERT";

    /** 已确认重复。 */
    public static final String CODE_CONFIRMED_DUPLICATE =
            "OBS_CONFIRMED_DUPLICATE";

    /** 疑似回退 / 重叠风险，不等同于已确认重号。 */
    public static final String CODE_DUPLICATE_RISK = "OBS_DUPLICATE_RISK";

    /** 槽停滞或疑似停滞。 */
    public static final String CODE_SLOT_STALLED = "OBS_SLOT_STALLED";

    /** 容量达到 CRITICAL 或越界。 */
    public static final String CODE_CAPACITY_CRITICAL =
            "OBS_CAPACITY_CRITICAL";

    /** 容量达到 WARNING。 */
    public static final String CODE_CAPACITY_WARNING =
            "OBS_CAPACITY_WARNING";

    /** DB_ONLY 恢复耗时超过阈值。 */
    public static final String CODE_RECOVERY_SLOW = "OBS_RECOVERY_SLOW";

    /** 观测数据源缺失。 */
    public static final String CODE_DATA_SOURCE_MISSING =
            "OBS_DATA_SOURCE_MISSING";

    /** 管理事件服务。 */
    private final AdminIncidentService incidentService;

    /** 观测配置，提供阈值和去重窗口。 */
    private final AdminConsoleProperties properties;

    public ObservationAlertService(AdminIncidentService incidentService,
                                   AdminConsoleProperties properties) {
        if (incidentService == null) {
            throw new IllegalArgumentException("incidentService must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        this.incidentService = incidentService;
        this.properties = properties;
    }

    /**
     * 评估一份观测报表并返回创建或复用的事件。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>已确认重复 -> P0 事件，建议人工复核权威数据；</li>
     *   <li>疑似回退 / 重叠 -> P1，建议隔离旧入口并评估 DB_ONLY；</li>
     *   <li>槽停滞 -> P1，建议人工确认调度和运行状态；</li>
     *   <li>容量 CRITICAL / 越界 -> P1，容量 WARNING -> P2；</li>
     *   <li>恢复耗时超过阈值 -> P2；</li>
     *   <li>开启数据源缺失告警且场景明确时 -> P2。</li>
     * </ol>
     *
     * <p>指纹包含来源类型、场景、槽、错误码和去重时间桶；同一窗口内重复
     * 评估会返回既有事件，不会创建第二条。</p>
     */
    public List<AdminIncidentRecord> evaluate(ObservationReport report,
                                               long nowMillis) {
        if (report == null) {
            throw new IllegalArgumentException("report must not be null");
        }
        List<AdminIncidentRecord> incidents =
                new ArrayList<AdminIncidentRecord>();

        evaluateDuplicates(report, nowMillis, incidents);
        evaluateStalls(report, nowMillis, incidents);
        evaluateCapacities(report, nowMillis, incidents);
        evaluateRecoveries(report, nowMillis, incidents);
        evaluateDataSource(report, nowMillis, incidents);
        return incidents;
    }

    private void evaluateDuplicates(ObservationReport report,
                                    long nowMillis,
                                    List<AdminIncidentRecord> incidents) {
        for (ObservationReport.DuplicateFinding finding : report.getDuplicates()) {
            boolean confirmed = finding.isConfirmed();
            String code = confirmed
                    ? CODE_CONFIRMED_DUPLICATE : CODE_DUPLICATE_RISK;
            incidents.add(incidentService.create(new AdminIncidentCreationRequest(
                    SOURCE_OBSERVATION_ALERT,
                    fingerprint(code, finding.getSceneId(), finding.getSlotId(),
                            nowMillis),
                    finding.getSceneId(),
                    finding.getSlotId(),
                    confirmed ? AdminIncidentSeverity.P0
                            : AdminIncidentSeverity.P1,
                    singletonCodes(code),
                    code + " on " + finding.getSceneId()
                            + "/" + finding.getSlotId(),
                    buildDuplicateSummary(finding),
                    confirmed
                            ? AdminIncidentService.RECOMMEND_MANUAL_REVIEW
                            : AdminIncidentService.RECOMMEND_PROMOTE_DB_ONLY,
                    confirmed
                            ? "A duplicate ID has already been confirmed. Repair "
                            + "and audit DB authority before any recovery action."
                            : "Redis rollback or overlap risk is observed. "
                            + "Isolate the old allocate entry, then evaluate a "
                            + "DB_ONLY epoch promotion before resuming."),
                    nowMillis));
        }
    }

    private void evaluateStalls(ObservationReport report,
                                long nowMillis,
                                List<AdminIncidentRecord> incidents) {
        for (ObservationReport.StallFinding finding : report.getStalls()) {
            incidents.add(incidentService.create(new AdminIncidentCreationRequest(
                    SOURCE_OBSERVATION_ALERT,
                    fingerprint(CODE_SLOT_STALLED, finding.getSceneId(),
                            finding.getSlotId(), nowMillis),
                    finding.getSceneId(),
                    finding.getSlotId(),
                    AdminIncidentSeverity.P1,
                    singletonCodes(CODE_SLOT_STALLED),
                    CODE_SLOT_STALLED + " on " + finding.getSceneId()
                            + "/" + finding.getSlotId(),
                    "Slot is stalled; runtimeState=" + finding.getRuntimeState()
                            + ", epoch=" + finding.getEpoch()
                            + ", routeVersion=" + finding.getRouteVersion()
                            + ", reasons=" + finding.getReasons(),
                    AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                    "Verify scheduling, slot runtime state and operator action "
                            + "before resuming; do not reset authoritative state."),
                    nowMillis));
        }
    }

    private void evaluateCapacities(ObservationReport report,
                                    long nowMillis,
                                    List<AdminIncidentRecord> incidents) {
        for (ObservationReport.CapacityFinding finding : report.getCapacities()) {
            String level = finding.getLevel();
            boolean critical = finding.isOverCapacity()
                    || "CRITICAL".equalsIgnoreCase(level);
            // NORMAL 容量水位属于健康状态，不能进入告警事件。否则一个
            // 场景即使只有 1% 使用率也会在每次评估时生成 P2 事件，值班
            // 工作台会被噪音淹没，真正的容量风险反而会被忽略。
            if (!critical && !"WARNING".equalsIgnoreCase(level)) {
                continue;
            }
            String code = critical
                    ? CODE_CAPACITY_CRITICAL : CODE_CAPACITY_WARNING;
            incidents.add(incidentService.create(new AdminIncidentCreationRequest(
                    SOURCE_OBSERVATION_ALERT,
                    fingerprint(code, finding.getSceneId(), finding.getSlotId(),
                            nowMillis),
                    finding.getSceneId(),
                    finding.getSlotId(),
                    critical ? AdminIncidentSeverity.P1
                            : AdminIncidentSeverity.P2,
                    singletonCodes(code),
                    code + " on " + finding.getSceneId()
                            + "/" + finding.getSlotId(),
                    "Slot capacity usage=" + finding.getUsagePercent()
                            + "%, remaining=" + finding.getRemainingSequence()
                            + ", authorizedRemaining="
                            + finding.getAuthorizedRemainingSequence(),
                    AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                    "Plan a new epoch or ID rule before the sequence is exhausted; "
                            + "the platform never wraps localSeq."),
                    nowMillis));
        }
    }

    private void evaluateRecoveries(ObservationReport report,
                                    long nowMillis,
                                    List<AdminIncidentRecord> incidents) {
        long threshold =
                properties.getObservation().getRecoverySlowAfterMillis();
        for (ObservationReport.RecoveryFinding finding : report.getRecoveries()) {
            Long latency = finding.isTerminal() && finding.isRecovered()
                    ? finding.getLatencyMillis() : finding.getElapsedMillis();
            if (latency == null || latency < threshold) {
                continue;
            }
            incidents.add(incidentService.create(new AdminIncidentCreationRequest(
                    SOURCE_OBSERVATION_ALERT,
                    fingerprint(CODE_RECOVERY_SLOW, finding.getSceneId(),
                            finding.getSlotId(), nowMillis),
                    finding.getSceneId(),
                    finding.getSlotId(),
                    AdminIncidentSeverity.P2,
                    singletonCodes(CODE_RECOVERY_SLOW),
                    CODE_RECOVERY_SLOW + " on " + finding.getSceneId()
                            + "/" + finding.getSlotId(),
                    "DB_ONLY recovery is slow; sessionId="
                            + finding.getSessionId() + ", status="
                            + finding.getStatus() + ", latencyMillis=" + latency,
                    AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                    "Inspect the recovery session, new Redis bucket readiness and "
                            + "approval state; do not bypass the fenced protocol."),
                    nowMillis));
        }
    }

    private void evaluateDataSource(ObservationReport report,
                                    long nowMillis,
                                    List<AdminIncidentRecord> incidents) {
        if (!properties.getObservation().isAlertOnDataSourceMissing()
                || report.getSceneId() == null
                || (report.isReconciliationHistoryAvailable()
                && report.isFailoverHistoryAvailable()
                && report.isRecoveryHistoryAvailable())) {
            return;
        }
        incidents.add(incidentService.create(new AdminIncidentCreationRequest(
                SOURCE_OBSERVATION_ALERT,
                fingerprint(CODE_DATA_SOURCE_MISSING, report.getSceneId(), 0,
                        nowMillis),
                report.getSceneId(),
                0,
                AdminIncidentSeverity.P2,
                singletonCodes(CODE_DATA_SOURCE_MISSING),
                CODE_DATA_SOURCE_MISSING + " on " + report.getSceneId(),
                "Observation history is incomplete; reconciliation="
                        + report.isReconciliationHistoryAvailable()
                        + ", failover=" + report.isFailoverHistoryAvailable()
                        + ", recovery=" + report.isRecoveryHistoryAvailable(),
                AdminIncidentService.RECOMMEND_MANUAL_REVIEW,
                "Repair the missing observation data source before treating an "
                        + "empty finding list as healthy."),
                nowMillis));
    }

    /** 生成时间桶化的来源指纹，避免同一异常在去重窗口内重复建事件。 */
    private String fingerprint(String code,
                               String sceneId,
                               int slotId,
                               long nowMillis) {
        long window = properties.getObservation().getAlertDedupWindowMillis();
        long bucket = nowMillis / window;
        String source = SOURCE_OBSERVATION_ALERT + "|" + sceneId + "|"
                + slotId + "|" + code + "|" + bucket;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(source.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) {
                int unsigned = item & 0xff;
                builder.append(Character.forDigit(unsigned >>> 4, 16));
                builder.append(Character.forDigit(unsigned & 0x0f, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", ex);
        }
    }

    private static List<String> singletonCodes(String code) {
        List<String> codes = new ArrayList<String>(1);
        codes.add(code);
        return codes;
    }

    private static String buildDuplicateSummary(
            ObservationReport.DuplicateFinding finding) {
        return (finding.isConfirmed() ? "Confirmed duplicate" : "Duplicate risk")
                + "; reportId=" + finding.getReportId()
                + ", issueCode=" + finding.getIssueCode()
                + ", severity=" + finding.getSeverity()
                + ", message=" + finding.getMessage()
                + ", expected=" + finding.getExpected()
                + ", observed=" + finding.getObserved();
    }
}
