package com.meepio.middleware.aegis.id.core.intent;

import java.util.Collection;

/**
 * range_id 发起方持久化接口。
 *
 * <p>生产实现必须在调用 DB authorize 前完成 save(REQUESTED)。
 * 如果 save 失败，调用方必须停止授权请求，不能带着无法恢复的 rangeId 继续。</p>
 */
public interface RangeAuthorizationIntentStore {

    void save(RangeAuthorizationIntent intent);

    RangeAuthorizationIntent load(String rangeId);

    /** 返回当前进程可见的全部 range 意图，用于启动恢复和审计。 */
    Collection<RangeAuthorizationIntent> loadAll();
}
