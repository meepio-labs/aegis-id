package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * 生产观测告警评估测试。
 *
 * <p>告警服务只做“证据 -> 管理事件”的转换，不允许自动冻结槽或提升
 * epoch。测试重点验证级别映射、幂等去重，以及数据源缺失的可选告警
 * 不会把空报表伪装成健康。</p>
 */
public class ObservationAlertServiceTest {

    private static final String SCENE_ID = "order";
    private static final long DEDUP_WINDOW = 600_000L;
    private static final long SLOW_RECOVERY = 900_000L;
    private static final long NOW = 1_200_000L;

    private InMemoryAdminIncidentStore incidentStore;
    private AdminIncidentService incidentService;
    private AdminConsoleProperties properties;
    private ObservationAlertService service;

    @Before
    public void setUp() {
        incidentStore = new InMemoryAdminIncidentStore(100);
        incidentService = new AdminIncidentService(incidentStore);
        properties = new AdminConsoleProperties();
        properties.getObservation().setAlertDedupWindowMillis(DEDUP_WINDOW);
        properties.getObservation().setRecoverySlowAfterMillis(SLOW_RECOVERY);
        properties.getObservation().setAlertOnDataSourceMissing(false);
        service = new ObservationAlertService(incidentService, properties);
    }

    @Test
    public void shouldMapEvidenceToSeverityLevels() {
        List<AdminIncidentRecord> incidents =
                service.evaluate(riskReport(), NOW);

        Map<String, AdminIncidentRecord> byCode = byCode(incidents);
        assertEquals(AdminIncidentSeverity.P0,
                byCode.get(ObservationAlertService.CODE_CONFIRMED_DUPLICATE)
                        .getSeverity());
        assertEquals(AdminIncidentSeverity.P1,
                byCode.get(ObservationAlertService.CODE_DUPLICATE_RISK)
                        .getSeverity());
        assertEquals(AdminIncidentSeverity.P1,
                byCode.get(ObservationAlertService.CODE_SLOT_STALLED)
                        .getSeverity());
        assertEquals(AdminIncidentSeverity.P1,
                byCode.get(ObservationAlertService.CODE_CAPACITY_CRITICAL)
                        .getSeverity());
        assertEquals(AdminIncidentSeverity.P2,
                byCode.get(ObservationAlertService.CODE_CAPACITY_WARNING)
                        .getSeverity());
        assertEquals(AdminIncidentSeverity.P2,
                byCode.get(ObservationAlertService.CODE_RECOVERY_SLOW)
                        .getSeverity());
        assertEquals(6, incidents.size());
        for (AdminIncidentRecord incident : incidents) {
            assertEquals(ObservationAlertService.SOURCE_OBSERVATION_ALERT,
                    incident.getSourceType());
        }
    }

    /**
     * 同一异常在去重窗口内必须复用事件。
     *
     * <p>自动调度和手动评估可能同时执行。如果每次评估都新建事件，
     * 一次持续 30 分钟的容量风险可能产生几十条 P1，值班工作台会被
     * 淹没，无法看清真实影响范围。</p>
     */
    @Test
    public void shouldDeduplicateAlertsWithinConfiguredWindow() {
        List<AdminIncidentRecord> first = service.evaluate(riskReport(), NOW);
        List<AdminIncidentRecord> replay =
                service.evaluate(riskReport(), NOW + 100_000L);
        long firstCount = incidentStore.list(
                new com.meepio.middleware.aegis.id.admin.incident.AdminIncidentQuery(
                        100, SCENE_ID, null, null, null,
                        ObservationAlertService.SOURCE_OBSERVATION_ALERT)).size();

        assertEquals(first.size(), replay.size());
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).getEventId(), replay.get(i).getEventId());
        }
        assertEquals(6, firstCount);
    }

    /** 进入新的去重时间桶后允许再次提醒，用于持续风险升级。 */
    @Test
    public void shouldCreateNewAlertAfterDedupWindow() {
        service.evaluate(riskReport(), NOW);
        service.evaluate(riskReport(), NOW + DEDUP_WINDOW);

        assertEquals(12, incidentStore.list(
                new com.meepio.middleware.aegis.id.admin.incident.AdminIncidentQuery(
                        100, SCENE_ID, null, null, null,
                        ObservationAlertService.SOURCE_OBSERVATION_ALERT)).size());
    }

    /** NORMAL 容量水位是健康状态，不能生成噪音事件。 */
    @Test
    public void shouldNotAlertForNormalCapacityLevel() {
        ObservationReport report = report(true, true, true,
                Collections.<ObservationReport.DuplicateFinding>emptyList(),
                Collections.<ObservationReport.StallFinding>emptyList(),
                Collections.singletonList(capacity("NORMAL")),
                Collections.<ObservationReport.RecoveryFinding>emptyList());

        assertEquals(0, service.evaluate(report, NOW).size());
    }

    /**
     * 数据源缺失告警默认关闭，避免控制面刚接入时被初始化噪音淹没。
     *
     * <p>开启后必须生成 P2 事件，提醒值班先修复证据源；此时“空列表”
     * 不能被解释为没有风险。</p>
     */
    @Test
    public void shouldOptionallyAlertWhenDataSourceIsMissing() {
        assertFalse(properties.getObservation().isAlertOnDataSourceMissing());
        assertEquals(0, service.evaluate(missingDataSourceReport(), NOW).size());

        properties.getObservation().setAlertOnDataSourceMissing(true);
        List<AdminIncidentRecord> incidents =
                service.evaluate(missingDataSourceReport(), NOW);

        assertEquals(1, incidents.size());
        assertEquals(ObservationAlertService.CODE_DATA_SOURCE_MISSING,
                incidents.get(0).getCriticalCodes().get(0));
        assertEquals(AdminIncidentSeverity.P2, incidents.get(0).getSeverity());
    }

    private static Map<String, AdminIncidentRecord> byCode(
            List<AdminIncidentRecord> incidents) {
        Map<String, AdminIncidentRecord> result =
                new HashMap<String, AdminIncidentRecord>();
        for (AdminIncidentRecord incident : incidents) {
            result.put(incident.getCriticalCodes().get(0), incident);
        }
        return result;
    }

    private ObservationReport riskReport() {
        return report(true, true, true,
                Arrays.asList(
                        duplicate(true),
                        duplicate(false)),
                Collections.singletonList(stall()),
                Arrays.asList(capacity("WARNING"), capacity("CRITICAL")),
                Collections.singletonList(recovery()));
    }

    private ObservationReport missingDataSourceReport() {
        return report(false, false, false,
                Collections.<ObservationReport.DuplicateFinding>emptyList(),
                Collections.<ObservationReport.StallFinding>emptyList(),
                Collections.<ObservationReport.CapacityFinding>emptyList(),
                Collections.<ObservationReport.RecoveryFinding>emptyList());
    }

    private static ObservationReport report(
            boolean reconciliationAvailable,
            boolean failoverAvailable,
            boolean recoveryAvailable,
            List<ObservationReport.DuplicateFinding> duplicates,
            List<ObservationReport.StallFinding> stalls,
            List<ObservationReport.CapacityFinding> capacities,
            List<ObservationReport.RecoveryFinding> recoveries) {
        return new ObservationReport(
                NOW,
                SCENE_ID,
                100,
                1,
                1,
                reconciliationAvailable,
                failoverAvailable,
                recoveryAvailable,
                new ObservationReport.Summary(
                        1, 1, 0, 0, 1, 0, 0, SLOW_RECOVERY, 1, 1),
                duplicates,
                Collections.<ObservationReport.SkipFinding>emptyList(),
                stalls,
                recoveries,
                capacities);
    }

    private static ObservationReport.DuplicateFinding duplicate(boolean confirmed) {
        return new ObservationReport.DuplicateFinding(
                "report-001", SCENE_ID, 3, NOW,
                confirmed ? "BUSINESS_DUPLICATE_ID" : "REDIS_EPOCH_ROLLBACK",
                "CRITICAL", confirmed, "duplicate evidence",
                "100", "100");
    }

    private static ObservationReport.StallFinding stall() {
        return new ObservationReport.StallFinding(
                SCENE_ID, 3, "FROZEN", 18L, 1L,
                Collections.singletonList("RUNTIME_STATE_FROZEN"), NOW, 100L);
    }

    private static ObservationReport.CapacityFinding capacity(String level) {
        return new ObservationReport.CapacityFinding(
                SCENE_ID, 3, "UNIQUE_TREND", "V1_SLOT8_SEQ55", "NORMAL",
                80L, 100L, 100L, 100L, 80L, 20L, 20L, 10L,
                80D, false, level);
    }

    private static ObservationReport.RecoveryFinding recovery() {
        return new ObservationReport.RecoveryFinding(
                "recovery-001", SCENE_ID, 3, "RECOVERED", true, true,
                NOW - SLOW_RECOVERY, NOW, SLOW_RECOVERY, SLOW_RECOVERY, null);
    }
}
