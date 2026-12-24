package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentRecord;

import java.util.ArrayList;
import java.util.List;

/**
 * 观测告警通知服务。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>把已落库事件转换为脱敏、不可变的通知载荷；</li>
 *   <li>遍历所有启用通道；</li>
 *   <li>按 minimum-severity 过滤，P0 通道只接收 P0，P2 通道接收全部；</li>
 *   <li>逐个调用 Webhook 客户端；</li>
 *   <li>单通道异常只转换为 FAILED 结果，不阻断后续通道；</li>
 *   <li>返回每个通道的送达结果，供审计和值班排障。</li>
 * </ol>
 *
 * <p>安全边界：该服务不创建事件、不推进事件状态、不冻结槽、不提升
 * epoch。通知失败不代表告警评估失败，通知成功也不代表事件已处理。</p>
 */
public final class ObservationAlertNotificationService {

    /** 通知配置，提供通道、级别阈值和超时。 */
    private final AdminConsoleProperties properties;

    /** Webhook 客户端，自动配置默认使用 HttpURLConnection 实现。 */
    private final ObservationWebhookClient webhookClient;

    public ObservationAlertNotificationService(
            AdminConsoleProperties properties,
            ObservationWebhookClient webhookClient) {
        if (properties == null) {
            throw new IllegalArgumentException("properties must not be null");
        }
        if (webhookClient == null) {
            throw new IllegalArgumentException(
                    "webhookClient must not be null");
        }
        this.properties = properties;
        this.webhookClient = webhookClient;
    }

    /**
     * 外发一个已存在的管理事件。
     *
     * <p>即使所有通道失败，方法也返回结果而不是抛异常。事件中心是
     * 告警的权威记录，通知只是旁路；把外呼失败伪装成评估失败会让
     * 调用方误以为事件没有创建。</p>
     */
    public ObservationAlertNotificationResult notify(
            AdminIncidentRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("record must not be null");
        }
        ObservationAlertNotification notification =
                ObservationAlertNotification.from(record);
        List<ObservationAlertChannelResult> results =
                new ArrayList<ObservationAlertChannelResult>();
        int successCount = 0;
        int failureCount = 0;

        AdminConsoleProperties.AlertNotification configuration =
                properties.getAlertNotification();
        if (configuration.isEnabled()) {
            for (AdminConsoleProperties.AlertNotification.Channel channel
                    : configuration.getChannels()) {
                if (!isChannelEligible(channel, notification)) {
                    continue;
                }
                ObservationAlertChannelResult result;
                try {
                    result = webhookClient.send(notification, channel);
                } catch (RuntimeException ex) {
                    result = new ObservationAlertChannelResult(
                            channel.getId(), "WEBHOOK", "FAILED",
                            failureMessage(ex), 0L);
                }
                results.add(result);
                if ("SUCCESS".equals(result.getStatus())) {
                    successCount++;
                } else {
                    failureCount++;
                }
            }
        }

        return new ObservationAlertNotificationResult(
                notification.getEventId(), results.size(), successCount,
                failureCount, results);
    }

    /**
     * 判断通道是否接收该事件。
     *
     * <p>P0.ordinal()=0、P1=1、P2=2。事件级别数值小于等于通道阈值时
     * 才发送，因此 P0 通道只接收 P0，P2 通道接收 P0/P1/P2。</p>
     */
    private boolean isChannelEligible(
            AdminConsoleProperties.AlertNotification.Channel channel,
            ObservationAlertNotification notification) {
        return channel != null
                && channel.isEnabled()
                && channel.getMinimumSeverity() != null
                && notification.getSeverity().ordinal()
                <= channel.getMinimumSeverity().ordinal();
    }

    private static String failureMessage(RuntimeException ex) {
        String message = ex.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = ex.getClass().getName();
        }
        return message.length() > 512 ? message.substring(0, 512) : message;
    }
}
