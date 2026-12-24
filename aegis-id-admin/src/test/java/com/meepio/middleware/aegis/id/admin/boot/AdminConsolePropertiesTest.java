package com.meepio.middleware.aegis.id.admin.boot;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.fail;

/**
 * 管理后台配置边界测试。
 *
 * <p>重点覆盖告警外发配置：该能力会把生产事件发送到外部系统，配置错误
 * 不能在运行期被静默忽略，否则会出现“看起来已通知、实际无人收到”的
 * 值班盲区。</p>
 */
public class AdminConsolePropertiesTest {

    /** 生成一个已满足基础管理后台条件的配置对象。 */
    private AdminConsoleProperties enabledProperties() {
        AdminConsoleProperties properties = new AdminConsoleProperties();
        properties.setEnabled(true);
        properties.setToken("test-token");
        return properties;
    }

    private AdminConsoleProperties.AlertNotification.Channel channel(
            String id, String url) {
        AdminConsoleProperties.AlertNotification.Channel channel =
                new AdminConsoleProperties.AlertNotification.Channel();
        channel.setId(id);
        channel.setUrl(url);
        return channel;
    }

    @Test
    public void shouldAcceptValidAlertNotificationConfiguration() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(true);
        properties.getAlertNotification().setChannels(Collections.singletonList(
                channel("oncall", "https://example.test/hook")));

        properties.validateForEnabled();
    }

    @Test
    public void shouldRejectEnabledNotificationWithoutEnabledChannel() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(true);
        AdminConsoleProperties.AlertNotification.Channel channel =
                channel("oncall", "https://example.test/hook");
        channel.setEnabled(false);
        properties.getAlertNotification().setChannels(
                Collections.singletonList(channel));

        assertFailure(properties,
                "requires at least one enabled channel");
    }

    @Test
    public void shouldRejectDuplicateChannelId() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(true);
        properties.getAlertNotification().setChannels(Arrays.asList(
                channel("oncall", "https://example.test/hook"),
                channel("oncall", "https://backup.test/hook")));

        assertFailure(properties, "channel id must be unique");
    }

    @Test
    public void shouldRejectNonHttpChannelUrl() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(true);
        properties.getAlertNotification().setChannels(Collections.singletonList(
                channel("oncall", "ftp://example.test/hook")));

        assertFailure(properties, "must be an HTTP or HTTPS URL");
    }

    @Test
    public void shouldRejectHalfConfiguredSecret() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(true);
        AdminConsoleProperties.AlertNotification.Channel channel =
                channel("oncall", "https://example.test/hook");
        channel.setSecretValue("secret");
        properties.getAlertNotification().setChannels(
                Collections.singletonList(channel));

        assertFailure(properties, "secret-value requires secret-header");
    }

    @Test
    public void shouldRejectMissingSeverity() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(true);
        AdminConsoleProperties.AlertNotification.Channel channel =
                channel("oncall", "https://example.test/hook");
        channel.setMinimumSeverity(null);
        properties.getAlertNotification().setChannels(
                Collections.singletonList(channel));

        assertFailure(properties, "minimum-severity must not be null");
    }

    @Test
    public void shouldIgnoreChannelConfigurationWhenNotificationDisabled() {
        AdminConsoleProperties properties = enabledProperties();
        properties.getAlertNotification().setEnabled(false);
        properties.getAlertNotification().setChannels(Collections.singletonList(
                channel("oncall", "not-a-url")));

        properties.validateForEnabled();
    }

    private void assertFailure(AdminConsoleProperties properties,
                               String expectedMessage) {
        try {
            properties.validateForEnabled();
            fail("configuration must fail: " + expectedMessage);
        } catch (IllegalStateException ex) {
            if (ex.getMessage() == null
                    || !ex.getMessage().contains(expectedMessage)) {
                throw new AssertionError(
                        "unexpected failure: " + ex.getMessage(), ex);
            }
        }
    }
}
