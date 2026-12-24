package com.meepio.middleware.aegis.id.admin.observation;

import com.meepio.middleware.aegis.id.admin.boot.AdminConsoleProperties;

/**
 * 观测告警 Webhook 客户端 SPI。
 *
 * <p>自动配置默认提供基于 HttpURLConnection 的实现，宿主也可以替换为
 * 公司统一的 HTTP 客户端、网关 SDK 或消息通道适配器。实现必须遵守：
 * 不吞掉异常、不重试到无限期、不修改事件本身。</p>
 */
public interface ObservationWebhookClient {

    /**
     * 向一个通道发送事件通知。
     *
     * @param notification 已脱敏的不可变事件载荷
     * @param channel      通道配置
     * @return 成功或失败的通道结果
     */
    ObservationAlertChannelResult send(
            ObservationAlertNotification notification,
            AdminConsoleProperties.AlertNotification.Channel channel);
}
