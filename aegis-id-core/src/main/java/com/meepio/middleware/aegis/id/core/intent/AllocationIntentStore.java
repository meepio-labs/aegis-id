package com.meepio.middleware.aegis.id.core.intent;

import java.util.Collection;

/** alloc_id 发起方持久化接口。 */
public interface AllocationIntentStore {

    void save(AllocationIntent intent);

    AllocationIntent load(String allocId);

    /** 返回当前进程可见的全部意图，用于启动恢复和审计。 */
    Collection<AllocationIntent> loadAll();
}