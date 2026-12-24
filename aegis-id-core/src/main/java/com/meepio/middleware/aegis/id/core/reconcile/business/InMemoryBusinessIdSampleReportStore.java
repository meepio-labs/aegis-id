package com.meepio.middleware.aegis.id.core.reconcile.business;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存版业务 ID 抽样对账报告存储。
 *
 * <p>该实现用于本地开发、最小控制面验证和测试。它只保证单进程最近记录
 * 可查询，不保证重启后仍在，也不保证多实例一致。生产应替换为 DB 存储
 * 或审计平台实现。</p>
 */
public final class InMemoryBusinessIdSampleReportStore
        implements BusinessIdSampleReportStore {
    /** 最大保留条数，防止长时间运行进程无限占用内存。 */
    private final int capacity;

    /** reportId -> 最新报告。LinkedHashMap 保持写入顺序。 */
    private final Map<String, BusinessIdSampleReport> reports =
            new LinkedHashMap<String, BusinessIdSampleReport>();

    public InMemoryBusinessIdSampleReportStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized void record(BusinessIdSampleReport report) {
        if (report == null || report.getReportId() == null
                || report.getReportId().trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "business report must have reportId");
        }
        reports.remove(report.getReportId());
        reports.put(report.getReportId(), report);
        while (reports.size() > capacity) {
            String oldest = reports.keySet().iterator().next();
            reports.remove(oldest);
        }
    }

    @Override
    public synchronized BusinessIdSampleReport get(String reportId) {
        if (reportId == null) {
            return null;
        }
        return reports.get(reportId);
    }

    @Override
    public synchronized List<BusinessIdSampleReport> list(int limit,
            String sceneId) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        List<BusinessIdSampleReport> result =
                new ArrayList<BusinessIdSampleReport>();
        for (BusinessIdSampleReport report : reports.values()) {
            if (sceneId != null && !sceneId.equals(report.getSceneId())) {
                continue;
            }
            result.add(report);
        }
        result.sort(new Comparator<BusinessIdSampleReport>() {
            @Override
            public int compare(BusinessIdSampleReport left,
                    BusinessIdSampleReport right) {
                int byTime = Long.compare(right.getCheckedAtMillis(),
                        left.getCheckedAtMillis());
                if (byTime != 0) {
                    return byTime;
                }
                return right.getReportId().compareTo(left.getReportId());
            }
        });
        int size = Math.min(result.size(), limit);
        return new ArrayList<BusinessIdSampleReport>(result.subList(0, size));
    }
}
