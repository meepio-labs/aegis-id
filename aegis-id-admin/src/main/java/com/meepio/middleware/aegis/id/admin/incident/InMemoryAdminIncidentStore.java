package com.meepio.middleware.aegis.id.admin.incident;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存事件存储。
 *
 * <p>该实现用于本地开发、测试和没有 DB 基础设施的最小演示环境。容量
 * 满时插入会失败而不是丢弃旧事件：P0 事件属于安全证据，不能被新事件
 * 静默挤出。生产环境应使用 MyBatis 实现，或提供公司事件中心适配。</p>
 */
public final class InMemoryAdminIncidentStore implements AdminIncidentStore {

    /** 最大保留事件数；到容量后必须显式扩容或切换持久化实现。 */
    private final int capacity;

    /** eventId -> 事件快照，同时保留插入顺序。 */
    private final Map<String, AdminIncidentRecord> records =
            new LinkedHashMap<String, AdminIncidentRecord>();

    /** sourceFingerprint -> eventId，实现检测报告重放幂等。 */
    private final Map<String, String> fingerprints =
            new LinkedHashMap<String, String>();

    public InMemoryAdminIncidentStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("incident capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized boolean insert(AdminIncidentRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("incident record must not be null");
        }
        if (records.containsKey(record.getEventId())
                || fingerprints.containsKey(record.getSourceFingerprint())) {
            return false;
        }
        if (records.size() >= capacity) {
            throw new IllegalStateException(
                    "incident store capacity exhausted: " + capacity);
        }
        records.put(record.getEventId(), record);
        fingerprints.put(record.getSourceFingerprint(), record.getEventId());
        return true;
    }

    @Override
    public synchronized AdminIncidentRecord get(String eventId) {
        if (eventId == null) {
            return null;
        }
        return records.get(eventId);
    }

    @Override
    public synchronized AdminIncidentRecord getBySourceFingerprint(
            String sourceFingerprint) {
        if (sourceFingerprint == null) {
            return null;
        }
        String eventId = fingerprints.get(sourceFingerprint);
        return eventId == null ? null : records.get(eventId);
    }

    @Override
    public synchronized boolean updateStatus(String eventId,
            AdminIncidentStatus expectedStatus,
            AdminIncidentStatus targetStatus,
            long updatedAtMillis) {
        AdminIncidentRecord current = get(eventId);
        if (current == null || current.getStatus() != expectedStatus) {
            return false;
        }
        records.put(eventId, current.withStatus(targetStatus, updatedAtMillis));
        return true;
    }

    @Override
    public synchronized boolean attachTicket(String eventId,
            String ticketId,
            String ticketUrl,
            AdminIncidentTicketStatus ticketStatus,
            String ticketError,
            long updatedAtMillis) {
        AdminIncidentRecord current = get(eventId);
        if (current == null) {
            return false;
        }
        records.put(eventId, current.withTicket(ticketId, ticketUrl, ticketStatus,
                ticketError, updatedAtMillis));
        return true;
    }

    @Override
    public synchronized List<AdminIncidentRecord> list(AdminIncidentQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException("incident query limit must be positive");
        }
        List<AdminIncidentRecord> result = new ArrayList<AdminIncidentRecord>();
        for (AdminIncidentRecord record : records.values()) {
            if (matches(record, query)) {
                result.add(record);
                if (result.size() >= query.getLimit()) {
                    break;
                }
            }
        }
        return result;
    }

    private static boolean matches(AdminIncidentRecord record,
                                   AdminIncidentQuery query) {
        if (query.getSceneId() != null
                && !query.getSceneId().equals(record.getSceneId())) {
            return false;
        }
        if (query.getSlotId() != null
                && query.getSlotId().intValue() != record.getSlotId()) {
            return false;
        }
        if (query.getStatus() != null && query.getStatus() != record.getStatus()) {
            return false;
        }
        if (query.getSeverity() != null && query.getSeverity() != record.getSeverity()) {
            return false;
        }
        if (query.getSourceType() != null
                && !query.getSourceType().equals(record.getSourceType())) {
            return false;
        }
        return true;
    }
}
