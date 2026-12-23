package com.meepio.middleware.aegis.id.core.reconcile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存版对账执行记录存储。
 *
 * <p>该实现用于本地开发、最小控制面验证和测试。它只保证单进程最近记录
 * 可查询，不保证重启后仍在，也不保证多实例一致。生产应替换为 DB 存储
 * 或审计平台实现。</p>
 */
public final class InMemoryReconciliationReportStore
        implements ReconciliationReportStore {
    /** 最大保留条数，防止长时间运行进程无限占用内存。 */
    private final int capacity;

    /** reportId -> 最新记录。LinkedHashMap 保持写入顺序。 */
    private final Map<String, ReconciliationExecutionRecord> records =
            new LinkedHashMap<String, ReconciliationExecutionRecord>();

    public InMemoryReconciliationReportStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized void record(ReconciliationExecutionRecord record) {
        if (record == null || record.getReportId() == null
                || record.getReportId().trim().isEmpty()) {
            throw new IllegalArgumentException("reconciliation record must have reportId");
        }
        records.remove(record.getReportId());
        records.put(record.getReportId(), record);
        while (records.size() > capacity) {
            String oldest = records.keySet().iterator().next();
            records.remove(oldest);
        }
    }

    @Override
    public synchronized ReconciliationExecutionRecord get(String reportId) {
        if (reportId == null) {
            return null;
        }
        return records.get(reportId);
    }

    @Override
    public synchronized List<ReconciliationExecutionRecord> list(int limit,
            String sceneId, Integer slotId, ReconciliationExecutionStatus status) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        List<ReconciliationExecutionRecord> result =
                new ArrayList<ReconciliationExecutionRecord>();
        for (ReconciliationExecutionRecord record : records.values()) {
            if (sceneId != null && !sceneId.equals(record.getSceneId())) {
                continue;
            }
            if (slotId != null && slotId.intValue() != record.getSlotId()) {
                continue;
            }
            if (status != null && status != record.getStatus()) {
                continue;
            }
            result.add(record);
        }
        result.sort(new Comparator<ReconciliationExecutionRecord>() {
            @Override
            public int compare(ReconciliationExecutionRecord left,
                    ReconciliationExecutionRecord right) {
                int byTime = Long.compare(right.getStartedAtMillis(),
                        left.getStartedAtMillis());
                if (byTime != 0) {
                    return byTime;
                }
                return right.getReportId().compareTo(left.getReportId());
            }
        });
        int size = Math.min(result.size(), limit);
        return new ArrayList<ReconciliationExecutionRecord>(result.subList(0, size));
    }
}
