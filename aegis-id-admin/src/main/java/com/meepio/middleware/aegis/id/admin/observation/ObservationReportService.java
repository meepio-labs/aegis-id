package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverQuery;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverSession;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverStatus;
import com.meepio.middleware.aegis.id.admin.failover.SlotFailoverStore;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryQuery;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoverySession;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStatus;
import com.meepio.middleware.aegis.id.admin.recovery.SlotRecoveryStore;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneQuery;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.model.SlotRuntimeState;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionRecord;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationExecutionStatus;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationReportStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生产观测报表聚合服务。
 *
 * <p>服务只读取数据，不写入 DB、Redis 或管理审计。其核心职责是把分散在
 * 场景表、槽状态、对账报告、故障切换会话和恢复会话中的证据，整理成值班
 * 可以直接解释的五个视图：重复、跳号、停滞、恢复延迟和容量。</p>
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>按 sceneId 读取场景；未过滤时最多读取 1000 个场景；</li>
 *   <li>逐场景读取槽状态，形成 scene → slots 的权威快照；</li>
 *   <li>读取最近的对账记录，并按 scene + slot 找到最新一条；</li>
 *   <li>扫描稳定错误码，输出“已确认重复”和“疑似回退风险”；</li>
 *   <li>扫描 PROMOTED 故障切换会话，估算永久跳号尾部；</li>
 *   <li>扫描恢复会话，输出执行中、成功、取消和失败的耗时；</li>
 *   <li>用布局容量和权威 authorizedEnd 计算容量水位；</li>
 *   <li>汇总计数并返回不可变报表。</li>
 * </ol>
 *
 * <p>报表中的跳号是上界估算，恢复耗时是会话观测值；它们都不能替代
 * 权威状态机或完整审计链。</p>
 */
public final class ObservationReportService {

    /** 已确认重复的稳定错误码。只有这些代码能把 finding 标为 confirmed。 */
    private static final Set<String> CONFIRMED_DUPLICATE_CODES;

    /** 怀疑 Redis 状态回退或拆段不一致的风险错误码，不能标为已确认重复。 */
    private static final Set<String> DUPLICATE_RISK_CODES;

    static {
        Set<String> confirmed = new HashSet<String>();
        confirmed.add("BUSINESS_DUPLICATE_ID");
        confirmed.add("BUSINESS_SAMPLE_BUSINESS_KEY_DUPLICATED");
        confirmed.add("DB_ACTIVE_RANGES_OVERLAP");
        confirmed.add("BUSINESS_RANGE_OVERLAP");
        CONFIRMED_DUPLICATE_CODES = Collections.unmodifiableSet(confirmed);

        Set<String> risk = new HashSet<String>();
        risk.add("REDIS_EPOCH_ROLLBACK");
        risk.add("REDIS_ROUTE_VERSION_ROLLBACK");
        risk.add("REDIS_RANGE_BOUNDARY_MISMATCH");
        risk.add("REDIS_ALLOC_MISSING");
        risk.add("REDIS_ALLOC_MISMATCH");
        DUPLICATE_RISK_CODES = Collections.unmodifiableSet(risk);
    }

    /** 权威发号服务，用于读取场景契约和槽状态。 */
    private final AegisIdService idService;

    /** 对账执行记录存储，可为空；为空时重复与停滞视图必须显式标记不完整。 */
    private final ReconciliationReportStore reportStore;

    /** DB_ONLY 故障切换会话存储，可为空；为空时跳号视图不完整。 */
    private final SlotFailoverStore failoverStore;

    /** DB_ONLY 恢复会话存储，可为空；为空时恢复延迟视图不完整。 */
    private final SlotRecoveryStore recoveryStore;

    /** 管理后台报表阈值配置。 */
    private final AdminConsoleProperties properties;

    public ObservationReportService(AegisIdService idService,
                                    ReconciliationReportStore reportStore,
                                    SlotFailoverStore failoverStore,
                                    SlotRecoveryStore recoveryStore,
                                    AdminConsoleProperties properties) {
        if (idService == null) {
            throw new IllegalArgumentException("idService must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        this.idService = idService;
        this.reportStore = reportStore;
        this.failoverStore = failoverStore;
        this.recoveryStore = recoveryStore;
        this.properties = properties;
    }

    /**
     * 生成一次观测报表。
     *
     * <p>nowMillis 由调用方传入，便于测试冻结时间；生产控制层传当前时间。
     * 该方法不修改任何状态，失败时直接抛出底层存储异常，不返回半真半假的
     * “成功报表”。</p>
     */
    public ObservationReport report(ObservationReportQuery query, long nowMillis) {
        if (query == null) {
            throw new IllegalArgumentException("query must not be null");
        }
        query.validate();
        properties.getObservation().validate();

        // Step 1：读取场景。指定 sceneId 时走 getScene，避免全量列表分页
        // 截断；未指定时最多读取 1000 个场景，防止管理后台变成全量扫描。
        List<Scene> scenes = readScenes(query.getSceneId());

        // Step 2：建立 scene -> slots 的权威快照。容量和停滞都基于这份
        // 快照，避免后续多个视图重复访问 AegisIdService。
        Map<String, List<SlotState>> slotsByScene =
                new LinkedHashMap<String, List<SlotState>>();
        int slotCount = 0;
        for (Scene scene : scenes) {
            List<SlotState> slots = safeSlots(scene.getSceneId());
            slotsByScene.put(scene.getSceneId(), slots);
            slotCount += slots.size();
        }

        // Step 3：读取三个只读证据源。store 为空时列表为空，但报表顶部
        // 会显式标记数据源不可用，避免把“没有查询到”误读为“没有发生”。
        List<ReconciliationExecutionRecord> reconciliationRecords =
                readReconciliationRecords(query);
        List<SlotFailoverSession> failoverSessions =
                readFailoverSessions(query);
        List<SlotRecoverySession> recoverySessions =
                readRecoverySessions(query);

        // Step 4：为每个 scene + slot 保留最新对账记录。存储通常已按时间
        // 倒序返回，这里仍按 startedAtMillis 防御性比较，避免实现变化影响
        // 停滞判断。
        Map<SlotKey, ReconciliationExecutionRecord> latestReconciliations =
                latestReconciliations(reconciliationRecords);

        List<ObservationReport.DuplicateFinding> duplicates =
                new ArrayList<ObservationReport.DuplicateFinding>();
        collectDuplicates(reconciliationRecords, duplicates);

        List<ObservationReport.SkipFinding> skips =
                new ArrayList<ObservationReport.SkipFinding>();
        collectSkips(failoverSessions, skips);

        List<ObservationReport.StallFinding> stalls =
                new ArrayList<ObservationReport.StallFinding>();
        List<ObservationReport.CapacityFinding> capacities =
                new ArrayList<ObservationReport.CapacityFinding>();
        collectSlotViews(scenes, slotsByScene, latestReconciliations,
                nowMillis, stalls, capacities);

        List<ObservationReport.RecoveryFinding> recoveries =
                new ArrayList<ObservationReport.RecoveryFinding>();
        collectRecoveries(recoverySessions, nowMillis, recoveries);

        ObservationReport.Summary summary = summarize(
                duplicates, skips, stalls, recoveries, capacities);

        return new ObservationReport(nowMillis, query.getSceneId(),
                query.getHistoryLimit(), scenes.size(), slotCount,
                reportStore != null, failoverStore != null,
                recoveryStore != null, summary, duplicates, skips, stalls,
                recoveries, capacities);
    }

    /** 读取目标场景列表；指定场景时直接读取权威场景对象。 */
    private List<Scene> readScenes(String sceneId) {
        if (sceneId != null) {
            Scene scene = idService.getScene(sceneId);
            if (scene == null) {
                return Collections.emptyList();
            }
            return Collections.singletonList(scene);
        }
        List<Scene> scenes = idService.listScenes(new SceneQuery(
                1000, 0, null, null, null));
        return scenes == null ? Collections.<Scene>emptyList() : scenes;
    }

    /** 读取场景下全部槽状态，并防御存储实现返回 null。 */
    private List<SlotState> safeSlots(String sceneId) {
        List<SlotState> slots = idService.listSlots(sceneId);
        return slots == null ? Collections.<SlotState>emptyList() : slots;
    }

    private List<ReconciliationExecutionRecord> readReconciliationRecords(
            ObservationReportQuery query) {
        if (reportStore == null) {
            return Collections.emptyList();
        }
        List<ReconciliationExecutionRecord> records = reportStore.list(
                query.getHistoryLimit(), query.getSceneId(), null, null);
        return records == null
                ? Collections.<ReconciliationExecutionRecord>emptyList()
                : records;
    }

    private List<SlotFailoverSession> readFailoverSessions(
            ObservationReportQuery query) {
        if (failoverStore == null) {
            return Collections.emptyList();
        }
        List<SlotFailoverSession> sessions = failoverStore.list(
                new SlotFailoverQuery(query.getHistoryLimit(),
                        query.getSceneId(), null, null));
        return sessions == null
                ? Collections.<SlotFailoverSession>emptyList() : sessions;
    }

    private List<SlotRecoverySession> readRecoverySessions(
            ObservationReportQuery query) {
        if (recoveryStore == null) {
            return Collections.emptyList();
        }
        List<SlotRecoverySession> sessions = recoveryStore.list(
                new SlotRecoveryQuery(query.getHistoryLimit(),
                        query.getSceneId(), null, null));
        return sessions == null
                ? Collections.<SlotRecoverySession>emptyList() : sessions;
    }

    /** 找出每个槽最新的一条对账执行记录。 */
    private Map<SlotKey, ReconciliationExecutionRecord> latestReconciliations(
            List<ReconciliationExecutionRecord> records) {
        Map<SlotKey, ReconciliationExecutionRecord> result =
                new HashMap<SlotKey, ReconciliationExecutionRecord>();
        for (ReconciliationExecutionRecord record : records) {
            SlotKey key = new SlotKey(record.getSceneId(), record.getSlotId());
            ReconciliationExecutionRecord current = result.get(key);
            if (current == null
                    || record.getStartedAtMillis() > current.getStartedAtMillis()) {
                result.put(key, record);
            }
        }
        return result;
    }

    /**
     * 收集重复与疑似重复。
     *
     * <p>错误码分为两组是本报表的关键安全边界：业务样本重复、业务键重复、
     * DB 活动授权重叠、业务 range 重叠可以称为 confirmed；Redis epoch 或
     * cursor 回退只能称为 risk，必须继续查证据，不能直接向业务宣告重号。</p>
     */
    private void collectDuplicates(
            List<ReconciliationExecutionRecord> records,
            List<ObservationReport.DuplicateFinding> result) {
        for (ReconciliationExecutionRecord record : records) {
            for (ReconciliationIssue issue : record.getIssues()) {
                String code = issue.getCode();
                boolean confirmed = CONFIRMED_DUPLICATE_CODES.contains(code);
                boolean risk = DUPLICATE_RISK_CODES.contains(code);
                if (!confirmed && !risk) {
                    continue;
                }
                result.add(new ObservationReport.DuplicateFinding(
                        record.getReportId(), record.getSceneId(),
                        record.getSlotId(), record.getFinishedAtMillis(), code,
                        issue.getSeverity().name(), confirmed,
                        issue.getMessage(), issue.getExpected(),
                        issue.getObserved()));
            }
        }
    }

    /**
     * 收集 DB_ONLY 提升后的跳号估算。
     *
     * <p>只有 PROMOTED 表示 DB 权威已推进到 safeAuthorizedEnd；其他状态
     * 不能提前把不确定尾部算作跳号。估算值可能包含未实际发出的号码，
     * 因此只用于容量与事故影响的上界评估。</p>
     */
    private void collectSkips(List<SlotFailoverSession> sessions,
                              List<ObservationReport.SkipFinding> result) {
        for (SlotFailoverSession session : sessions) {
            if (session.getStatus() != SlotFailoverStatus.PROMOTED) {
                continue;
            }
            long skipped = Math.max(0L,
                    session.getSafeAuthorizedEnd() - session.getDbAuthorizedEnd());
            result.add(new ObservationReport.SkipFinding(
                    session.getSessionId(), session.getSceneId(),
                    session.getSlotId(), session.getExpectedEpoch(),
                    session.getPromotedEpoch(), session.getDbAuthorizedEnd(),
                    session.getSafeAuthorizedEnd(), skipped,
                    session.getUpdatedAtMillis()));
        }
    }

    /**
     * 生成停滞和容量视图。
     *
     * <p>停滞判断按槽聚合多个原因：运行态非 NORMAL、最近对账失败、最近
     * 对账超过阈值。已关闭场景属于预期只读状态，不因缺少新对账而计入
     * 停滞；但容量视图仍会展示，便于审计历史号码空间。</p>
     */
    private void collectSlotViews(List<Scene> scenes,
                                  Map<String, List<SlotState>> slotsByScene,
                                  Map<SlotKey, ReconciliationExecutionRecord> latest,
                                  long nowMillis,
                                  List<ObservationReport.StallFinding> stalls,
                                  List<ObservationReport.CapacityFinding> capacities) {
        AdminConsoleProperties.Observation observation =
                properties.getObservation();
        for (Scene scene : scenes) {
            boolean closed = scene.getStatus() != null
                    && scene.getStatus().name().equals("CLOSED");
            for (SlotState slot : slotsByScene.get(scene.getSceneId())) {
                SlotKey key = new SlotKey(scene.getSceneId(), slot.getSlotId());
                ReconciliationExecutionRecord record = latest.get(key);
                List<String> reasons = new ArrayList<String>();
                if (slot.getRuntimeState() != null
                        && slot.getRuntimeState() != SlotRuntimeState.NORMAL) {
                    reasons.add("RUNTIME_STATE_" + slot.getRuntimeState().name());
                }
                Long lastAt = null;
                long lastAge = 0L;
                if (record == null) {
                    if (!closed) {
                        reasons.add(reportStore == null
                                ? "RECONCILIATION_HISTORY_UNAVAILABLE"
                                : "NO_RECONCILIATION_RECORD");
                    }
                } else {
                    lastAt = Long.valueOf(record.getFinishedAtMillis());
                    lastAge = Math.max(0L, nowMillis - record.getFinishedAtMillis());
                    if (!closed && record.getStatus()
                            == ReconciliationExecutionStatus.FAILED) {
                        reasons.add("LAST_RECONCILIATION_FAILED");
                    } else if (!closed
                            && lastAge > observation.getStallWarningAfterMillis()) {
                        reasons.add("RECONCILIATION_STALE");
                    }
                }
                if (!reasons.isEmpty()) {
                    stalls.add(new ObservationReport.StallFinding(
                            scene.getSceneId(), slot.getSlotId(),
                            slot.getRuntimeState() == null ? "UNKNOWN"
                                    : slot.getRuntimeState().name(),
                            slot.getEpoch(), slot.getRouteVersion(), reasons,
                            lastAt, lastAge));
                }
                capacities.add(capacityFinding(scene, slot));
            }
        }
    }

    /**
     * 计算槽容量。
     *
     * <p>容量基数是 maxSequence + 1，即 sequence 0 到 maxSequence 的全部
     * 可用值。used 取 initialLocalSeq、currentSeq、authorizedEnd 的最大值，
     * 表示“已预占即消耗”。若 used 超过容量基数，报表直接标记 CRITICAL
     * 并保留越界事实，不能把百分比截断后掩盖异常。</p>
     */
    private ObservationReport.CapacityFinding capacityFinding(
            Scene scene, SlotState slot) {
        IdLayout layout = scene.getLayout();
        long maxSequence = layout.maxSequence();
        long basis = maxSequence + 1L;
        long used = Math.max(scene.getInitialLocalSeq(),
                Math.max(slot.getCurrentSeq(), slot.getAuthorizedEnd()));
        boolean overCapacity = used > basis;
        long remaining = Math.max(0L, basis - used);
        long authorizedRemaining = Math.max(0L, basis - slot.getAuthorizedEnd());
        long localUnconsumed = Math.max(0L,
                slot.getAuthorizedEnd() - slot.getCurrentSeq());
        double usage = overCapacity
                ? 100.0
                : (used * 100.0d) / basis;

        AdminConsoleProperties.Observation observation =
                properties.getObservation();
        String level;
        if (overCapacity
                || usage >= observation.getCapacityCriticalPercent()) {
            level = "CRITICAL";
        } else if (usage >= observation.getCapacityWarnPercent()) {
            level = "WARNING";
        } else {
            level = "NORMAL";
        }

        return new ObservationReport.CapacityFinding(scene.getSceneId(),
                slot.getSlotId(), scene.getMode().name(), layout.name(),
                slot.getRuntimeState() == null ? "UNKNOWN"
                        : slot.getRuntimeState().name(),
                slot.getCurrentSeq(), slot.getAuthorizedEnd(), maxSequence,
                basis, used, remaining, authorizedRemaining, localUnconsumed,
                usage, overCapacity, level);
    }

    /**
     * 生成恢复会话观测。
     *
     * <p>非终态会话使用 now - createdAt 作为 elapsed；终态会话使用
     * updatedAt - createdAt 作为 latency。RECOVERED 才计入成功恢复，
     * CANCELED / FAILED 只保留处置耗时和错误证据。</p>
     */
    private void collectRecoveries(List<SlotRecoverySession> sessions,
                                   long nowMillis,
                                   List<ObservationReport.RecoveryFinding> result) {
        for (SlotRecoverySession session : sessions) {
            boolean terminal = session.isTerminal();
            boolean recovered = session.getStatus()
                    == SlotRecoveryStatus.RECOVERED;
            Long elapsed = terminal ? null
                    : Long.valueOf(Math.max(0L, nowMillis - session.getCreatedAtMillis()));
            Long latency = terminal ? Long.valueOf(Math.max(0L,
                    session.getUpdatedAtMillis() - session.getCreatedAtMillis()))
                    : null;
            result.add(new ObservationReport.RecoveryFinding(
                    session.getSessionId(), session.getSceneId(),
                    session.getSlotId(), session.getStatus().name(), terminal,
                    recovered, session.getCreatedAtMillis(),
                    session.getUpdatedAtMillis(), elapsed, latency,
                    session.getErrorMessage()));
        }
    }

    /** 汇总五个视图的计数；所有计数只描述本次查询窗口。 */
    private ObservationReport.Summary summarize(
            List<ObservationReport.DuplicateFinding> duplicates,
            List<ObservationReport.SkipFinding> skips,
            List<ObservationReport.StallFinding> stalls,
            List<ObservationReport.RecoveryFinding> recoveries,
            List<ObservationReport.CapacityFinding> capacities) {
        int confirmed = 0;
        int risk = 0;
        for (ObservationReport.DuplicateFinding finding : duplicates) {
            if (finding.isConfirmed()) {
                confirmed++;
            } else {
                risk++;
            }
        }

        long skippedTotal = 0L;
        for (ObservationReport.SkipFinding finding : skips) {
            skippedTotal += finding.getEstimatedSkippedCount();
        }

        int activeRecovery = 0;
        int recoveredRecovery = 0;
        long maxRecoveryLatency = 0L;
        for (ObservationReport.RecoveryFinding finding : recoveries) {
            if (!finding.isTerminal()) {
                activeRecovery++;
            }
            if (finding.isRecovered()) {
                recoveredRecovery++;
                if (finding.getLatencyMillis() != null
                        && finding.getLatencyMillis().longValue()
                        > maxRecoveryLatency) {
                    maxRecoveryLatency = finding.getLatencyMillis().longValue();
                }
            }
        }

        int warning = 0;
        int critical = 0;
        for (ObservationReport.CapacityFinding finding : capacities) {
            if ("CRITICAL".equals(finding.getLevel())) {
                critical++;
            } else if ("WARNING".equals(finding.getLevel())) {
                warning++;
            }
        }

        return new ObservationReport.Summary(confirmed, risk, skips.size(),
                skippedTotal, stalls.size(), activeRecovery, recoveredRecovery,
                maxRecoveryLatency, warning, critical);
    }

    /** scene + slot 的复合键，避免把场景名拼接字符串带来的歧义。 */
    private static final class SlotKey {
        private final String sceneId;
        private final int slotId;

        private SlotKey(String sceneId, int slotId) {
            this.sceneId = sceneId;
            this.slotId = slotId;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof SlotKey)) {
                return false;
            }
            SlotKey that = (SlotKey) other;
            return slotId == that.slotId
                    && (sceneId == null ? that.sceneId == null
                    : sceneId.equals(that.sceneId));
        }

        @Override
        public int hashCode() {
            int result = sceneId == null ? 0 : sceneId.hashCode();
            result = 31 * result + slotId;
            return result;
        }
    }
}
