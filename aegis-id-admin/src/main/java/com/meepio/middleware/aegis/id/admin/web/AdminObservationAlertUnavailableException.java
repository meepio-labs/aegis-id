package com.meepio.middleware.aegis.id.admin.web;

/**
 * 观测告警能力未装配时抛出的 503 异常。
 *
 * <p>事件中心是观测告警的落库依赖。宿主显式关闭事件中心时，报表和趋势
 * 仍然只读可用，但告警评估不能伪造“评估成功、没有事件”的响应。因此该端点
 * 必须返回 503，提示值班人员先开启事件中心或改用只读报表。</p>
 */
public final class AdminObservationAlertUnavailableException
        extends RuntimeException {

    public AdminObservationAlertUnavailableException(String message) {
        super(message);
    }
}
