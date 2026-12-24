package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentCreationRequest;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentService;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import com.meepio.middleware.aegis.id.admin.incident.InMemoryAdminIncidentStore;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * 观测告警通知服务测试。
 *
 * <p>重点验证两个容易引发事故的边界：</p>
 * <ol>
 *   <li>级别过滤：P0 专用通道不能被普通 P2 噪音淹没；</li>
 *   <li>单通道失败：外呼异常不能阻断其他通道，也不能让调用方误以为
 *       事件本身创建失败。</li>
 * </ol>
 */
public class ObservationAlertNotificationServiceTest {

    @Test
    public void shouldFilterChannelsBySeverityAndEnabledState() {
        RecordingClient client = new RecordingClient(true);
        ObservationAlertNotificationService service =
                new ObservationAlertNotificationService(
                        properties(), client);

        service.notify(incident(AdminIncidentSeverity.P1, "event-p1"));

        assertEquals(Collections.singletonList("all"), client.channelIds);
    }

    @Test
    public void shouldSendP0ToBothP0AndP2Channels() {
        RecordingClient client = new RecordingClient(true);
        ObservationAlertNotificationService service =
                new ObservationAlertNotificationService(
                        properties(), client);

        service.notify(incident(AdminIncidentSeverity.P0, "event-p0"));

        assertEquals(java.util.Arrays.asList("failing", "all"),
                client.channelIds);
    }

    @Test
    public void shouldContinueAfterChannelFailure() {
        ObservationWebhookClient client = new ObservationWebhookClient() {
            @Override
            public ObservationAlertChannelResult send(
                    ObservationAlertNotification notification,
                    AdminConsoleProperties.AlertNotification.Channel channel) {
                if ("failing".equals(channel.getId())) {
                    throw new IllegalStateException("webhook endpoint down");
                }
                return new ObservationAlertChannelResult(channel.getId(),
                        "WEBHOOK", "SUCCESS", "HTTP 200", 1L);
            }
        };
        ObservationAlertNotificationService service =
                new ObservationAlertNotificationService(properties(), client);

        ObservationAlertNotificationResult result =
                service.notify(incident(AdminIncidentSeverity.P0,
                        "event-partial-failure"));

        assertEquals(2, result.getAttemptedCount());
        assertEquals(1, result.getSuccessCount());
        assertEquals(1, result.getFailureCount());
        assertEquals("failing", result.getChannelResults().get(0).getChannelId());
        assertEquals("FAILED", result.getChannelResults().get(0).getStatus());
        assertEquals("webhook endpoint down",
                result.getChannelResults().get(0).getMessage());
    }

    private AdminConsoleProperties properties() {
        AdminConsoleProperties properties = new AdminConsoleProperties();
        properties.getAlertNotification().setEnabled(true);
        List<AdminConsoleProperties.AlertNotification.Channel> channels =
                new ArrayList<AdminConsoleProperties
                        .AlertNotification.Channel>();
        channels.add(channel("failing", AdminIncidentSeverity.P0, true));
        channels.add(channel("all", AdminIncidentSeverity.P2, true));
        channels.add(channel("disabled", AdminIncidentSeverity.P2, false));
        properties.getAlertNotification().setChannels(channels);
        return properties;
    }

    private AdminConsoleProperties.AlertNotification.Channel channel(
            String id, AdminIncidentSeverity severity, boolean enabled) {
        AdminConsoleProperties.AlertNotification.Channel channel =
                new AdminConsoleProperties.AlertNotification.Channel();
        channel.setId(id);
        channel.setUrl("https://example.test/hook");
        channel.setMinimumSeverity(severity);
        channel.setEnabled(enabled);
        return channel;
    }

    private AdminIncidentRecord incident(AdminIncidentSeverity severity,
                                          String fingerprint) {
        AdminIncidentService service = new AdminIncidentService(
                new InMemoryAdminIncidentStore(10));
        return service.create(new AdminIncidentCreationRequest(
                "OBSERVATION_ALERT", fingerprint, "order", 3, severity,
                Collections.singletonList("OBS_TEST"), "test incident",
                "test summary", "MANUAL_REVIEW", "test reason"), 100L);
    }

    private static final class RecordingClient
            implements ObservationWebhookClient {
        private final List<String> channelIds =
                new ArrayList<String>();
        private final boolean success;

        private RecordingClient(boolean success) {
            this.success = success;
        }

        @Override
        public ObservationAlertChannelResult send(
                ObservationAlertNotification notification,
                AdminConsoleProperties.AlertNotification.Channel channel) {
            channelIds.add(channel.getId());
            return new ObservationAlertChannelResult(channel.getId(),
                    "WEBHOOK", success ? "SUCCESS" : "FAILED", "test", 1L);
        }
    }
}
