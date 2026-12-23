package com.meepio.middleware.aegis.id.core.layout;

/**
 * 发号模式，也就是场景的 SLA 契约。
 *
 * <p>模式必须在场景创建时冻结，创建后不可修改。两种模式不能共用同一套
 * 热路径，否则会把“允许跳号换吞吐”和“严格连续”混在一个不可解释的协议里。</p>
 */
public enum IdMode {
    /** 唯一、趋势递增、允许跳号。 */
    UNIQUE_TREND,

    /** 严格连号，独立串行链路。 */
    STRICT_CONTIGUOUS
}
