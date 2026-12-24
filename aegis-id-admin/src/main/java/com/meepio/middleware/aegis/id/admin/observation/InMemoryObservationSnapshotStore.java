package com.meepio.middleware.aegis.id.admin.observation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存版观测快照存储。
 *
 * <p>用于本地演示和测试。容量满时显式拒绝新快照，避免用静默淘汰制造
 * “趋势看起来平稳”的假象。生产环境应配置 MyBatis 持久化实现。</p>
 */
public final class InMemoryObservationSnapshotStore
        implements ObservationSnapshotStore {

    /** 最大快照容量。 */
    private final int capacity;

    /** snapshotId -> 快照，LinkedHashMap 保持写入顺序。 */
    private final Map<String, ObservationSnapshot> snapshots =
            new LinkedHashMap<String, ObservationSnapshot>();

    public InMemoryObservationSnapshotStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException(
                    "observation snapshot capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized boolean insert(ObservationSnapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot must not be null");
        }
        if (snapshots.containsKey(snapshot.getSnapshotId())) {
            return false;
        }
        if (snapshots.size() >= capacity) {
            throw new IllegalStateException(
                    "observation snapshot store capacity exhausted: " + capacity);
        }
        snapshots.put(snapshot.getSnapshotId(), snapshot);
        return true;
    }

    @Override
    public synchronized List<ObservationSnapshot> list(
            ObservationSnapshotQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException(
                    "snapshot query limit must be positive");
        }
        List<ObservationSnapshot> result =
                new ArrayList<ObservationSnapshot>();
        for (ObservationSnapshot snapshot : snapshots.values()) {
            if (matches(snapshot, query)) {
                result.add(snapshot);
            }
        }
        Collections.sort(result, new Comparator<ObservationSnapshot>() {
            @Override
            public int compare(ObservationSnapshot left,
                               ObservationSnapshot right) {
                int byTime = Long.compare(left.getCapturedAtMillis(),
                        right.getCapturedAtMillis());
                return byTime != 0 ? byTime
                        : left.getSnapshotId().compareTo(right.getSnapshotId());
            }
        });
        int size = Math.min(query.getLimit(), result.size());
        return new ArrayList<ObservationSnapshot>(result.subList(0, size));
    }

    private static boolean matches(ObservationSnapshot snapshot,
                                   ObservationSnapshotQuery query) {
        if (query.getSceneId() != null
                && !query.getSceneId().equals(snapshot.getSceneId())) {
            return false;
        }
        return snapshot.getCapturedAtMillis() >= query.getFromMillis()
                && snapshot.getCapturedAtMillis() < query.getToMillis();
    }
}
