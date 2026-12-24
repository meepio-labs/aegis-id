package com.meepio.middleware.aegis.id.admin.recovery;

import java.util.List;

/**
 * 槽恢复会话存储 SPI。
 *
 * <p>生产实现必须满足三个正确性契约：</p>
 * <ol>
 *   <li>sessionId 全局唯一，插入冲突不能覆盖已有证据；</li>
 *   <li>状态推进必须携带 expectedStatus，并发操作只有一次生效；</li>
 *   <li>同一 scene + slot 只允许一个非终态会话，终态必须释放占位。</li>
 * </ol>
 */
public interface SlotRecoveryStore {

    /**
     * 插入新会话。
     *
     * @return true 表示插入成功；false 表示 sessionId 或活跃槽占位冲突
     */
    boolean insert(SlotRecoverySession session);

    /** 按会话 ID 查询；不存在时返回 null。 */
    SlotRecoverySession get(String sessionId);

    /**
     * 条件推进会话。
     *
     * @return true 表示 CAS 成功；false 表示会话不存在或状态已变化
     */
    boolean update(String sessionId,
                   SlotRecoveryStatus expectedStatus,
                   SlotRecoverySession target);

    /** 按条件查询会话，按创建时间倒序返回。 */
    List<SlotRecoverySession> list(SlotRecoveryQuery query);
}
