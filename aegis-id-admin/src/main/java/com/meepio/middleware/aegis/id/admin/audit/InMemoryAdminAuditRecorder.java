package com.meepio.middleware.aegis.id.admin.audit;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存版管理审计实现。
 *
 * <p>该实现只保证单进程内的最近记录可查询，不保证进程重启后审计仍在，
 * 也不保证多实例一致。它用于本地开发和最小控制面验证；生产必须替换为
 * 数据库或审计平台实现。</p>
 */
public final class InMemoryAdminAuditRecorder implements AdminAuditRecorder {

    /** 最大保留条数，防止长时间运行的本地进程无限占用内存。 */
    private final int capacity;

    /** operationId -> 最新审计快照。LinkedHashMap 维持插入顺序。 */
    private final Map<String, AdminAuditRecord> records =
            new LinkedHashMap<String, AdminAuditRecord>();

    public InMemoryAdminAuditRecorder(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized void record(AdminAuditRecord record) {
        if (record == null || record.getOperationId() == null
                || record.getOperationId().trim().isEmpty()) {
            throw new IllegalArgumentException("audit record must have operationId");
        }

        // 先移除再插入，保证 LinkedHashMap 的顺序代表最新写入时间。
        records.remove(record.getOperationId());
        records.put(record.getOperationId(), record);
        while (records.size() > capacity) {
            String oldest = records.keySet().iterator().next();
            records.remove(oldest);
        }
    }

    @Override
    public synchronized AdminAuditRecord get(String operationId) {
        if (operationId == null) {
            return null;
        }
        return records.get(operationId);
    }

    @Override
    public synchronized List<AdminAuditRecord> list(int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        List<AdminAuditRecord> snapshot =
                new ArrayList<AdminAuditRecord>(records.values());

        // 时间倒序；时间相同则按 operationId 稳定排序，便于测试和页面展示。
        snapshot.sort(new Comparator<AdminAuditRecord>() {
            @Override
            public int compare(AdminAuditRecord left, AdminAuditRecord right) {
                int byTime = Long.compare(right.getTimestampMillis(),
                        left.getTimestampMillis());
                if (byTime != 0) {
                    return byTime;
                }
                return right.getOperationId().compareTo(left.getOperationId());
            }
        });
        int size = Math.min(snapshot.size(), limit);
        return new ArrayList<AdminAuditRecord>(snapshot.subList(0, size));
    }
}
