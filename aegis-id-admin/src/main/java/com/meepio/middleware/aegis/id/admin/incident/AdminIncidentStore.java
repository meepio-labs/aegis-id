package com.meepio.middleware.aegis.id.admin.incident;

import java.util.List;

/**
 * 管理事件存储 SPI。
 *
 * <p>事件存储必须保证 {@code sourceFingerprint} 幂等：同一次检测报告重放
 * 时不能创建第二个 P0 事件。状态推进必须使用 expected status CAS，避免
 * 两个控制面实例并发处理同一事件。</p>
 */
public interface AdminIncidentStore {

    /**
     * 插入新事件。
     *
     * @param record 不可变事件快照
     * @return true 表示插入成功；false 表示 sourceFingerprint 已存在
     */
    boolean insert(AdminIncidentRecord record);

    /** 按事件 ID 查询；不存在时返回 null。 */
    AdminIncidentRecord get(String eventId);

    /** 按来源指纹查询；不存在时返回 null。 */
    AdminIncidentRecord getBySourceFingerprint(String sourceFingerprint);

    /**
     * 条件推进事件状态。
     *
     * @return true 表示 CAS 成功；false 表示事件不存在或状态已并发变化
     */
    boolean updateStatus(String eventId,
                         AdminIncidentStatus expectedStatus,
                         AdminIncidentStatus targetStatus,
                         long updatedAtMillis);

    /**
     * 写入工单联动结果。
     *
     * <p>该方法不校验事件状态，因为工单创建可能发生在事件处于 OPEN 或
     * PROCESSING 的任一阶段；事件已 CLOSED 时由服务层阻止继续联动。</p>
     */
    boolean attachTicket(String eventId,
                         String ticketId,
                         String ticketUrl,
                         AdminIncidentTicketStatus ticketStatus,
                         String ticketError,
                         long updatedAtMillis);

    /** 按条件查询事件列表，按创建时间倒序返回。 */
    List<AdminIncidentRecord> list(AdminIncidentQuery query);
}
