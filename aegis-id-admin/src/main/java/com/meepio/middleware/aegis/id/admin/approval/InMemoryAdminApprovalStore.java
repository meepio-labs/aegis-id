package com.meepio.middleware.aegis.id.admin.approval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存审批存储。
 *
 * <p>该实现只用于演示、单测和无 DB 基础设施的最小部署。服务重启后审批
 * 证据会丢失，因此不能作为生产审批链路使用；自动装配在有 MyBatis
 * 基础设施时会优先选择持久化实现。容量满时插入会被拒绝，不会删除旧
 * 审批证据；调用方必须改用持久化存储或清理容量配置。</p>
 */
public final class InMemoryAdminApprovalStore implements AdminApprovalStore {

    /** 容量上限；达到上限后拒绝插入，避免管理面内存无界放大或丢证据。 */
    private final int capacity;

    /** 审批表；访问全部加锁，保证插入与 CAS 状态推进互斥。 */
    private final Map<String, AdminApprovalRecord> records;

    public InMemoryAdminApprovalStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
        this.records = new LinkedHashMap<String, AdminApprovalRecord>();
    }

    @Override
    public synchronized boolean insert(AdminApprovalRecord record) {
        if (record == null || record.getApprovalId() == null) {
            throw new IllegalArgumentException("approval record must have id");
        }
        if (records.containsKey(record.getApprovalId())) {
            return false;
        }
        if (records.size() >= capacity) {
            // 审批记录是事故证据，不能为了接受新申请而静默删除最老记录。
            // 内存模式容量有限，满员时必须显式失败，让宿主切换持久化实现。
            throw new IllegalStateException(
                    "in-memory approval store is full: " + capacity);
        }
        records.put(record.getApprovalId(), record);
        return true;
    }

    @Override
    public synchronized AdminApprovalRecord get(String approvalId) {
        return approvalId == null ? null : records.get(approvalId);
    }

    @Override
    public synchronized boolean decide(String approvalId,
                                       AdminApprovalStatus expectedStatus,
                                       AdminApprovalRecord target) {
        AdminApprovalRecord current = get(approvalId);
        if (current == null || current.getStatus() != expectedStatus) {
            return false;
        }
        records.put(approvalId, target);
        return true;
    }

    @Override
    public synchronized boolean consume(String approvalId,
                                        AdminApprovalStatus expectedStatus,
                                        long consumedAtMillis) {
        AdminApprovalRecord current = get(approvalId);
        if (current == null || current.getStatus() != expectedStatus) {
            return false;
        }
        records.put(approvalId, current.withConsumed(consumedAtMillis));
        return true;
    }

    @Override
    public synchronized List<AdminApprovalRecord> list(AdminApprovalQuery query) {
        List<AdminApprovalRecord> matched = new ArrayList<AdminApprovalRecord>();
        for (AdminApprovalRecord record : records.values()) {
            if (matches(record, query)) {
                matched.add(record);
            }
        }
        // 新申请排在前面，便于管理后台优先处理待办。
        matched.sort(new Comparator<AdminApprovalRecord>() {
            @Override
            public int compare(AdminApprovalRecord left, AdminApprovalRecord right) {
                int byTime = Long.compare(right.getCreatedAtMillis(),
                        left.getCreatedAtMillis());
                return byTime != 0 ? byTime
                        : right.getApprovalId().compareTo(left.getApprovalId());
            }
        });
        return matched.subList(0, Math.min(query.getLimit(), matched.size()));
    }

    private static boolean matches(AdminApprovalRecord record,
                                   AdminApprovalQuery query) {
        return matchesText(query.getSceneId(), record.getSceneId())
                && matchesSlot(query.getSlotId(), record.getSlotId())
                && matchesText(query.getOperationType(), record.getOperationType())
                && (query.getStatus() == null || query.getStatus() == record.getStatus())
                && matchesText(query.getRequesterId(), record.getRequesterId());
    }

    private static boolean matchesText(String expected, String actual) {
        return expected == null || expected.equals(actual);
    }

    private static boolean matchesSlot(Integer expected, Integer actual) {
        return expected == null || expected.equals(actual);
    }
}
