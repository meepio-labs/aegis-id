package com.meepio.middleware.aegis.id.admin.web;

/**
 * 观测告警通知能力未装配时抛出的 503 异常。
 *
 * <p>通知依赖两个显式开关：事件中心必须开启，通知通道也必须显式配置。
 * 任一依赖缺失时，事件可能已经存在，但不能伪造“已通知”；该异常让
 * 调用方清楚地区分“事件创建成功”和“外部提醒送达”。</p>
 */
public final class AdminObservationNotificationUnavailableException
        extends RuntimeException {

    public AdminObservationNotificationUnavailableException(String message) {
        super(message);
    }
}
