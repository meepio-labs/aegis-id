package com.meepio.middleware.aegis.id.admin.web;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.boot.AdminTokenVerifier;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecord;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditRecorder;
import com.meepio.middleware.aegis.id.admin.audit.AdminAuditStatus;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentCreationRequest;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertChannelResult;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotification;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotificationResult;
import com.meepio.middleware.aegis.id.admin.observation.ObservationAlertNotificationService;
import com.meepio.middleware.aegis.id.admin.observation.InMemoryObservationSnapshotStore;
import com.meepio.middleware.aegis.id.admin.observation.ObservationReportService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationTrendService;
import com.meepio.middleware.aegis.id.admin.observation.ObservationWebhookClient;
import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.security.AdminSecurityManager;
import com.meepio.middleware.aegis.id.admin.security.StaticTokenAdminSecurityManager;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 观测告警手动外发 HTTP 边界测试。
 *
 * <p>外发是事件中心之后的旁路动作，因此接口必须遵守四个边界：</p>
 * <ol>
 *   <li>必须具备 OBSERVATION_ALERT_NOTIFY 权限；</li>
 *   <li>事件中心和通知配置缺失时返回 503，不伪造通知结果；</li>
 *   <li>每个手动动作都留下 SUBMITTED -> SUCCESS / FAILED 审计链；</li>
 *   <li>部分通道失败时 HTTP 操作仍成功，但逐通道结果和审计状态暴露失败。</li>
 * </ol>
 */
public class AegisIdObservationNotificationControllerTest {

    private static final String TOKEN = "test-admin-token";

    private AdminIncidentService incidentService;
    private AdminAuditRecorder auditRecorder;
    private AdminIncidentRecord incident;

    @Before
    public void setUp() {
        incidentService = new AdminIncidentService(
                new InMemoryAdminIncidentStore(10));
        incident = incidentService.create(new AdminIncidentCreationRequest(
                "OBSERVATION_ALERT", "notify-test", "order", 3,
                AdminIncidentSeverity.P0,
                Collections.singletonList("OBS_TEST"), "test incident",
                "test summary", "MANUAL_REVIEW", "test reason"), 100L);
        auditRecorder = mock(AdminAuditRecorder.class);
    }

    /** VIEWER 只读角色不能触发外部通知，防止普通查看人员污染告警群。 */
    @Test
    public void shouldRejectViewerWithoutNotifyPermission() throws Exception {
        performNotify(manager(AdminRole.VIEWER), notificationService(true))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        verify(auditRecorder, never()).record(any(AdminAuditRecord.class));
    }

    /**
     * ONCALL 角色的完整成功链路。
     *
     * <p>审计必须先写 SUBMITTED，再写 SUCCESS。若缺少第一条记录，事后
     * 只能看到结果无法证明是谁在何时发起过外发。</p>
     */
    @Test
    public void shouldNotifyWithSubmittedAndSuccessAudit() throws Exception {
        performNotify(manager(AdminRole.ONCALL), notificationService(true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.eventId")
                        .value(incident.getEventId()))
                .andExpect(jsonPath("$.result.attemptedCount").value(2))
                .andExpect(jsonPath("$.result.successCount").value(2));

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.SUBMITTED,
                captor.getAllValues().get(0).getStatus());
        assertEquals(AdminAuditStatus.SUCCESS,
                captor.getAllValues().get(1).getStatus());
        assertEquals("OBSERVATION_ALERT_NOTIFY",
                captor.getAllValues().get(1).getOperationType());
        assertEquals("eventId=" + incident.getEventId(),
                captor.getAllValues().get(0).getMessage());
    }

    /**
     * 部分通道失败时操作响应仍为 SUCCESS。
     *
     * <p>事件已经存在且可能有一个通道送达，因此不能把整个 HTTP 操作
     * 变成失败；调用方需要读取逐通道结果，审计写 FAILED 提醒值班补发。</p>
     */
    @Test
    public void shouldKeepOperationSuccessfulOnPartialChannelFailure()
            throws Exception {
        performNotify(manager(AdminRole.ONCALL), notificationService(false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.result.attemptedCount").value(2))
                .andExpect(jsonPath("$.result.successCount").value(1))
                .andExpect(jsonPath("$.result.failureCount").value(1))
                .andExpect(jsonPath("$.result.channelResults[0].status")
                        .value("FAILED"))
                .andExpect(jsonPath("$.result.channelResults[1].status")
                        .value("SUCCESS"));

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.FAILED,
                captor.getAllValues().get(1).getStatus());
    }

    /** 通知服务未装配时必须显式 503，而不是返回“没有可发送通道”。 */
    @Test
    public void shouldReturnServiceUnavailableWhenNotificationServiceMissing()
            throws Exception {
        buildMockMvc(manager(AdminRole.ONCALL), null).perform(
                        post("/api/observation/alerts/"
                                + incident.getEventId() + "/notify")
                                .queryParam("reason", "notification disabled")
                                .header(AegisIdObservationController.TOKEN_HEADER,
                                        TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code")
                        .value("OBSERVATION_NOTIFICATION_UNAVAILABLE"));

        verify(auditRecorder, never()).record(any(AdminAuditRecord.class));
    }

    /** 事件中心关闭时同样 503，且不能发送没有落库证据的临时对象。 */
    @Test
    public void shouldReturnServiceUnavailableWhenIncidentCenterMissing()
            throws Exception {
        buildMockMvc(manager(AdminRole.ONCALL), null).perform(
                        post("/api/observation/alerts/event-missing/notify")
                                .queryParam("reason", "incident center disabled")
                                .header(AegisIdObservationController.TOKEN_HEADER,
                                        TOKEN))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code")
                        .value("OBSERVATION_NOTIFICATION_UNAVAILABLE"));

        verify(auditRecorder, never()).record(any(AdminAuditRecord.class));
    }

    /** 不存在的事件返回 404；审计链记录 FAILED，便于追踪误操作。 */
    @Test
    public void shouldReturnNotFoundForUnknownEvent() throws Exception {
        buildMockMvc(manager(AdminRole.ONCALL), notificationService(true))
                .perform(post("/api/observation/alerts/event-unknown/notify")
                                .queryParam("reason", "verify unknown event")
                                .header(AegisIdObservationController.TOKEN_HEADER,
                                        TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        ArgumentCaptor<AdminAuditRecord> captor =
                ArgumentCaptor.forClass(AdminAuditRecord.class);
        verify(auditRecorder, times(2)).record(captor.capture());
        assertEquals(AdminAuditStatus.FAILED,
                captor.getAllValues().get(1).getStatus());
    }

    private ResultActions performNotify(
            AdminSecurityManager securityManager,
            ObservationAlertNotificationService service)
            throws Exception {
        return buildMockMvc(securityManager, service).perform(
                post("/api/observation/alerts/" + incident.getEventId()
                                + "/notify")
                        .queryParam("reason", "on-call manual notify")
                        .header(AegisIdObservationController.TOKEN_HEADER,
                                TOKEN));
    }

    private MockMvc buildMockMvc(
            AdminSecurityManager securityManager,
            ObservationAlertNotificationService notificationService) {
        AegisIdObservationController controller =
                new AegisIdObservationController(
                        new ObservationReportService(mock(AegisIdService.class),
                                null, null, null, new AdminConsoleProperties()),
                        new ObservationTrendService(
                                new InMemoryObservationSnapshotStore(10)),
                        null,
                        notificationService == null ? null : incidentService,
                        notificationService,
                        securityManager,
                        auditRecorder);
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new AdminApiExceptionHandler())
                .build();
    }

    private AdminSecurityManager manager(AdminRole role) {
        return new StaticTokenAdminSecurityManager(
                new AdminTokenVerifier(TOKEN), role.name().toLowerCase(),
                role.name(), role, "LOCAL_TOKEN");
    }

    private ObservationAlertNotificationService notificationService(
            boolean allSuccess) {
        AdminConsoleProperties properties = new AdminConsoleProperties();
        properties.getAlertNotification().setEnabled(true);
        for (int i = 0; i < 2; i++) {
            AdminConsoleProperties.AlertNotification.Channel channel =
                    new AdminConsoleProperties.AlertNotification.Channel();
            channel.setId("channel-" + i);
            channel.setUrl("https://example.test/hook");
            channel.setMinimumSeverity(AdminIncidentSeverity.P2);
            properties.getAlertNotification().getChannels().add(channel);
        }
        return new ObservationAlertNotificationService(properties,
                new ObservationWebhookClient() {
                    @Override
                    public ObservationAlertChannelResult send(
                            ObservationAlertNotification notification,
                            AdminConsoleProperties.AlertNotification.Channel channel) {
                        boolean success = allSuccess
                                || !"channel-0".equals(channel.getId());
                        return new ObservationAlertChannelResult(
                                channel.getId(), "WEBHOOK",
                                success ? "SUCCESS" : "FAILED", "test", 1L);
                    }
                });
    }
}
