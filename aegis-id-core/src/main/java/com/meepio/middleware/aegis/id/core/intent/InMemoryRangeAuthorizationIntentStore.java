package com.meepio.middleware.aegis.id.core.intent;

import com.meepio.middleware.aegis.id.core.AegisIdException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 内存版 range 意图存储，仅用于测试和本地开发。 */
public final class InMemoryRangeAuthorizationIntentStore
        implements RangeAuthorizationIntentStore {
    private final Map<String, RangeAuthorizationIntent> intents =
            new ConcurrentHashMap<String, RangeAuthorizationIntent>();

    @Override
    public void save(RangeAuthorizationIntent intent) {
        if (intent == null) {
            throw new AegisIdException("range intent must not be null");
        }
        intents.put(intent.getRangeId(), intent);
    }

    @Override
    public RangeAuthorizationIntent load(String rangeId) {
        return intents.get(rangeId);
    }

    @Override
    public Collection<RangeAuthorizationIntent> loadAll() {
        return Collections.unmodifiableList(
                new ArrayList<RangeAuthorizationIntent>(intents.values()));
    }
}
