package com.meepio.middleware.aegis.id.admin.observation;

import java.util.Collections;
import java.util.List;

/**
 * 一个事件在所有通知通道上的汇总结果。
 *
 * <p>该对象不表示事件处置完成：即使所有通道成功，事件仍需要值班在
 * 事件中心确认；即使所有通道失败，事件证据仍已完整落库。</p>
 */
public final class ObservationAlertNotificationResult {

    /** 被外发的事件 ID。 */
    private final String eventId;

    /** 尝试发送的通道数；被级别阈值过滤的通道不计入。 */
    private final int attemptedCount;

    /** 成功通道数。 */
    private final int successCount;

    /** 失败通道数。 */
    private final int failureCount;

    /** 每个通道的详细结果，按配置顺序返回。 */
    private final List<ObservationAlertChannelResult> channelResults;

    public ObservationAlertNotificationResult(
            String eventId,
            int attemptedCount,
            int successCount,
            int failureCount,
            List<ObservationAlertChannelResult> channelResults) {
        this.eventId = eventId;
        this.attemptedCount = attemptedCount;
        this.successCount = successCount;
        this.failureCount = failureCount;
        this.channelResults = Collections.unmodifiableList(channelResults);
    }

    public String getEventId() {
        return eventId;
    }

    public int getAttemptedCount() {
        return attemptedCount;
    }

    public int getSuccessCount() {
        return successCount;
    }

    public int getFailureCount() {
        return failureCount;
    }

    public List<ObservationAlertChannelResult> getChannelResults() {
        return channelResults;
    }
}
