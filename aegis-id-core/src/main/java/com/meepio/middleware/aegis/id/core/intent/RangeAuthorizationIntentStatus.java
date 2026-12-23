package com.meepio.middleware.aegis.id.core.intent;

/**
 * range_id 授权意图状态。
 *
 * <p>该状态只保存在发起方本地，用于恢复 DB 响应丢失的请求；
 * DB 中的 RangeGrantStatus 才是授权状态机权威。</p>
 */
public enum RangeAuthorizationIntentStatus {
    /** 意图已落盘，尚未获得 DB 确认。 */
    REQUESTED,

    /** DB 已返回授权结果；后续仍可通过同一 rangeId 幂等查询。 */
    GRANTED,

    /** 调用异常后无法判断 DB 是否提交成功，只能用原 rangeId 恢复。 */
    UNCERTAIN
}
