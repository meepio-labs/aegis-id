package com.meepio.middleware.aegis.id.admin.observation;

/**
 * 单个通知通道的执行结果。
 *
 * <p>结果总是保留失败信息，而不是只返回“已通知”。值班需要知道哪个
 * Webhook 没有送达，才能避免事件中心有记录但外部群没有提醒的盲区。</p>
 */
public final class ObservationAlertChannelResult {

    /** 通道配置 ID。 */
    private final String channelId;

    /** 通道类型；当前只支持 WEBHOOK。 */
    private final String channelType;

    /** SUCCESS / FAILED。 */
    private final String status;

    /** 失败原因或成功响应摘要。 */
    private final String message;

    /** 本次调用耗时，单位毫秒。 */
    private final long durationMillis;

    public ObservationAlertChannelResult(String channelId,
                                         String channelType,
                                         String status,
                                         String message,
                                         long durationMillis) {
        this.channelId = channelId;
        this.channelType = channelType;
        this.status = status;
        this.message = message;
        this.durationMillis = durationMillis;
    }

    public String getChannelId() {
        return channelId;
    }

    public String getChannelType() {
        return channelType;
    }

    public String getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public long getDurationMillis() {
        return durationMillis;
    }
}
