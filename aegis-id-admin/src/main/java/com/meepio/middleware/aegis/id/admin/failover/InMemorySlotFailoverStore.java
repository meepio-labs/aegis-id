package com.meepio.middleware.aegis.id.admin.failover;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存槽故障切换会话存储。
 *
 * <p>该实现用于本地开发和测试。生产环境必须使用 MyBatis 实现，因为
 * PROMOTING 状态可能跨进程崩溃：如果只有内存状态，操作员将无法知道
 * 审批单已被消费以及 DB 权威是否完成提升。</p>
 */
public final class InMemorySlotFailoverStore implements SlotFailoverStore {

    /** 最大保留会话数；容量耗尽时拒绝新会话，不静默丢弃故障证据。 */
    private final int capacity;

    /** sessionId -> 会话快照，LinkedHashMap 保持创建顺序。 */
    private final Map<String, SlotFailoverSession> sessions =
            new LinkedHashMap<String, SlotFailoverSession>();

    public InMemorySlotFailoverStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException(
                    "slot failover capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized boolean insert(SlotFailoverSession session) {
        if (session == null) {
            throw new IllegalArgumentException("session must not be null");
        }
        if (sessions.containsKey(session.getSessionId())) {
            return false;
        }
        if (sessions.size() >= capacity) {
            throw new IllegalStateException(
                    "slot failover store capacity exhausted: " + capacity);
        }
        sessions.put(session.getSessionId(), session);
        return true;
    }

    @Override
    public synchronized SlotFailoverSession get(String sessionId) {
        return sessionId == null ? null : sessions.get(sessionId);
    }

    @Override
    public synchronized boolean update(String sessionId,
                                       SlotFailoverStatus expectedStatus,
                                       SlotFailoverSession target) {
        SlotFailoverSession current = get(sessionId);
        if (current == null || current.getStatus() != expectedStatus) {
            return false;
        }
        sessions.put(sessionId, target);
        return true;
    }

    @Override
    public synchronized List<SlotFailoverSession> list(
            SlotFailoverQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("query must not be null");
        }
        List<SlotFailoverSession> result =
                new ArrayList<SlotFailoverSession>();
        // 倒序遍历插入表，让最新故障会话先返回，便于值班排查。
        List<SlotFailoverSession> snapshot =
                new ArrayList<SlotFailoverSession>(sessions.values());
        for (int i = snapshot.size() - 1; i >= 0; i--) {
            SlotFailoverSession session = snapshot.get(i);
            if (matches(session, query)) {
                result.add(session);
                if (result.size() >= query.getLimit()) {
                    break;
                }
            }
        }
        return result;
    }

    private static boolean matches(SlotFailoverSession session,
                                   SlotFailoverQuery query) {
        if (query.getSceneId() != null
                && !query.getSceneId().equals(session.getSceneId())) {
            return false;
        }
        if (query.getSlotId() != null
                && query.getSlotId().intValue() != session.getSlotId()) {
            return false;
        }
        return query.getStatus() == null
                || query.getStatus() == session.getStatus();
    }
}
