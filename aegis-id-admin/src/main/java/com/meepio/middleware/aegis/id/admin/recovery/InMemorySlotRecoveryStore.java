package com.meepio.middleware.aegis.id.admin.recovery;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存版恢复会话存储。
 *
 * <p>只用于本地开发和单元测试。RECOVERING 崩溃窗口必须跨进程恢复，
 * 生产应使用 MyBatis 实现或公司工单系统适配。</p>
 */
public final class InMemorySlotRecoveryStore implements SlotRecoveryStore {

    /** 最大保留会话数；超过后按插入顺序清理最旧会话。 */
    private final int capacity;

    /** 会话表；LinkedHashMap 保证默认查询顺序稳定。 */
    private final Map<String, SlotRecoverySession> sessions =
            new LinkedHashMap<String, SlotRecoverySession>();

    public InMemorySlotRecoveryStore(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
    }

    @Override
    public synchronized boolean insert(SlotRecoverySession session) {
        if (session == null) {
            throw new IllegalArgumentException("session must not be null");
        }
        if (sessions.containsKey(session.getSessionId())
                || activeScopeOccupied(session)) {
            return false;
        }
        if (sessions.size() >= capacity) {
            removeOldestTerminalSession();
        }
        sessions.put(session.getSessionId(), session);
        return true;
    }

    @Override
    public synchronized SlotRecoverySession get(String sessionId) {
        return sessionId == null ? null : sessions.get(sessionId);
    }

    @Override
    public synchronized boolean update(String sessionId,
                                       SlotRecoveryStatus expectedStatus,
                                       SlotRecoverySession target) {
        if (sessionId == null || expectedStatus == null || target == null) {
            return false;
        }
        SlotRecoverySession current = sessions.get(sessionId);
        if (current == null || current.getStatus() != expectedStatus) {
            return false;
        }
        if (!target.isTerminal() && activeScopeOccupied(target, sessionId)) {
            return false;
        }
        sessions.put(sessionId, target);
        return true;
    }

    @Override
    public synchronized List<SlotRecoverySession> list(SlotRecoveryQuery query) {
        if (query == null || query.getLimit() <= 0) {
            throw new IllegalArgumentException(
                    "slot recovery query limit must be positive");
        }
        List<SlotRecoverySession> result =
                new ArrayList<SlotRecoverySession>();
        for (SlotRecoverySession session : sessions.values()) {
            if (matches(session, query)) {
                result.add(session);
            }
        }
        result.sort(new Comparator<SlotRecoverySession>() {
            @Override
            public int compare(SlotRecoverySession left, SlotRecoverySession right) {
                int byTime = Long.compare(right.getCreatedAtMillis(),
                        left.getCreatedAtMillis());
                return byTime != 0 ? byTime
                        : right.getSessionId().compareTo(left.getSessionId());
            }
        });
        return result.size() > query.getLimit()
                ? new ArrayList<SlotRecoverySession>(
                        result.subList(0, query.getLimit()))
                : result;
    }

    /** 判断目标会话的活跃槽占位是否已被其他会话占用。 */
    private boolean activeScopeOccupied(SlotRecoverySession target) {
        return activeScopeOccupied(target, null);
    }

    /** 判断活跃槽占位是否被其他会话占用；excludeId 用于更新场景。 */
    private boolean activeScopeOccupied(SlotRecoverySession target,
                                        String excludeId) {
        String scope = target.activeScope();
        if (scope == null) {
            return false;
        }
        for (SlotRecoverySession session : sessions.values()) {
            if (excludeId != null
                    && excludeId.equals(session.getSessionId())) {
                continue;
            }
            if (scope.equals(session.activeScope())) {
                return true;
            }
        }
        return false;
    }

    /** 容量不足时优先清理终态历史；不能悄悄丢弃活跃事故证据。 */
    private void removeOldestTerminalSession() {
        String oldestTerminal = null;
        for (Map.Entry<String, SlotRecoverySession> entry
                : sessions.entrySet()) {
            if (entry.getValue().isTerminal()) {
                oldestTerminal = entry.getKey();
                break;
            }
        }
        if (oldestTerminal != null) {
            sessions.remove(oldestTerminal);
        }
    }

    private static boolean matches(SlotRecoverySession session,
                                   SlotRecoveryQuery query) {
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
