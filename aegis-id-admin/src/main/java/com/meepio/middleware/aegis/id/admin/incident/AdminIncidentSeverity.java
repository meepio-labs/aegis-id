package com.meepio.middleware.aegis.id.admin.incident;

/**
 * 管理事件级别。
 *
 * <p>级别来自平台检测语义，而不是外部告警系统自由填写的文本。当前自动
 * 事件只使用 {@code P0}：CRITICAL 对账差异表示可能破坏唯一性，必须优先于
 * 普通 WARN / INFO 差异处理。</p>
 */
public enum AdminIncidentSeverity {

    /** 可能重复发号、DB 权威不一致或控制面协议被破坏，需要立即处理。 */
    P0,

    /** 高风险但未证明唯一性已破坏，需要值班尽快确认。 */
    P1,

    /** 普通异常、容量预警或观测缺口，可以进入工单排期。 */
    P2
}
