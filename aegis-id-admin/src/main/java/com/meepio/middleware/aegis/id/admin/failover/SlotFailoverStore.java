package com.meepio.middleware.aegis.id.admin.failover;

import java.util.List;

/**
 * 槽故障切换会话存储 SPI。
 *
 * <p>存储必须保证 sessionId 唯一，并且所有状态推进都使用 expectedStatus
     * CAS。并发控制面实例只有一个能推进会话；失败方必须重新读取当前状态，
     * 不能覆盖已有隔离证据或安全前沿。</p>
 */
public interface SlotFailoverStore {

    /**
     * 插入新会话。
     *
     * @return true 表示插入成功；false 表示 sessionId 已存在
     */
    boolean insert(SlotFailoverSession session);

    /** 按 sessionId 查询；不存在时返回 null。 */
    SlotFailoverSession get(String sessionId);

    /**
     * 条件推进会话状态。
     *
     * @return true 表示 CAS 成功；false 表示会话不存在或状态已并发变化
     */
    boolean update(String sessionId,
                   SlotFailoverStatus expectedStatus,
                   SlotFailoverSession target);

    /** 按条件查询会话，按创建时间倒序返回。 */
    List<SlotFailoverSession> list(SlotFailoverQuery query);
}
