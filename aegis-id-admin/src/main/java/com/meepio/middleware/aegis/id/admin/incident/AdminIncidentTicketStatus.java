package com.meepio.middleware.aegis.id.admin.incident;

/**
 * 事件与外部工单的联动状态。
 *
 * <p>工单联动是观测能力，不是事件创建的前置条件。没有配置工单发布器时，
 * 事件仍然必须先落库；发布器失败时事件保持可查，并记录失败原因，供值班
 * 手动补建工单。</p>
 */
public enum AdminIncidentTicketStatus {

    /** 未配置外部工单发布器。 */
    NONE,

    /** 已取得外部工单 ID / 链接。 */
    LINKED,

    /** 发布器执行失败，事件仍保留在平台事件中心。 */
    FAILED
}
