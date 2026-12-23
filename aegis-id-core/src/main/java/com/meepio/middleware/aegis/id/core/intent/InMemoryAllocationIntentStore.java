package com.meepio.middleware.aegis.id.core.intent;

import com.meepio.middleware.aegis.id.core.AegisIdException;

import java.util.Map;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;

/** 内存意图存储，仅用于测试和本地开发。 */
public final class InMemoryAllocationIntentStore implements AllocationIntentStore {
    private final Map<String, AllocationIntent> intents =
            new ConcurrentHashMap<String, AllocationIntent>();

    @Override
    public void save(AllocationIntent intent) {
        if (intent == null) {
            throw new AegisIdException("intent must not be null");
        }
        intents.put(intent.getAllocId(), intent);
    }

    @Override
    public AllocationIntent load(String allocId) {
        return intents.get(allocId);
    }

    @Override
    public Collection<AllocationIntent> loadAll() {
        return Collections.unmodifiableList(new ArrayList<AllocationIntent>(intents.values()));
    }
}