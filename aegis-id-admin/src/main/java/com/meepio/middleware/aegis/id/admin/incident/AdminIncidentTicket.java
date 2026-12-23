package com.meepio.middleware.aegis.id.admin.incident;

import java.util.Objects;

/**
 * 外部工单系统返回的联动结果。
 *
 * <p>{@code ticketId} 是必填的稳定编号，用于后续把审批、恢复动作和复盘
 * 结论回写到同一张工单；{@code ticketUrl} 是可选跳转链接，只用于展示，
 * 不参与权限判断。</p>
 */
public final class AdminIncidentTicket {

    /** 外部工单 ID，例如 JIRA / OpsTicket 编号。 */
    private final String ticketId;

    /** 外部工单链接，可为空。 */
    private final String ticketUrl;

    public AdminIncidentTicket(String ticketId, String ticketUrl) {
        if (ticketId == null || ticketId.trim().isEmpty()) {
            throw new IllegalArgumentException("ticketId must not be blank");
        }
        this.ticketId = ticketId;
        this.ticketUrl = ticketUrl == null || ticketUrl.trim().isEmpty()
                ? null : ticketUrl.trim();
    }

    public String getTicketId() {
        return ticketId;
    }

    public String getTicketUrl() {
        return ticketUrl;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        AdminIncidentTicket that = (AdminIncidentTicket) other;
        return Objects.equals(ticketId, that.ticketId)
                && Objects.equals(ticketUrl, that.ticketUrl);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ticketId, ticketUrl);
    }

    @Override
    public String toString() {
        return "AdminIncidentTicket{ticketId='" + ticketId
                + "', ticketUrl='" + ticketUrl + "'}";
    }
}
