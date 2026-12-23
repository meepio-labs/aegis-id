package com.meepio.middleware.aegis.id.admin.incident;

/**
 * 外部工单系统发布 SPI。
 *
 * <p>宿主应用可以实现该接口，把 P0/P1 事件同步到公司工单、值班群或
 * Alertmanager。实现方必须遵守以下边界：</p>
 * <ul>
 *   <li>发布器只负责通知和登记，不参与事件幂等判断；</li>
 *   <li>抛出的 RuntimeException 不会阻止事件落库，平台会把 ticketStatus
 *       记录为 FAILED；</li>
 *   <li>外部系统不可用时应快速失败，不要在定时对账线程中长时间阻塞；
 *   <li>返回的 ticketId 必须稳定，便于后续把恢复审批和复盘结论关联回工单。</li>
 * </ul>
 */
public interface AdminIncidentTicketPublisher {

    /**
     * 发布一条管理事件到外部系统。
     *
     * @param incident 平台内已创建的事件快照
     * @return 外部工单 ID / 链接
     */
    AdminIncidentTicket publish(AdminIncidentRecord incident);
}
