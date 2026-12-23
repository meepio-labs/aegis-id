package com.meepio.middleware.aegis.id.core.intent;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class FileAllocationIntentStoreTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void shouldPersistAndReloadIntentAcrossStoreInstances() throws Exception {
        Path directory = temporaryFolder.newFolder("intents").toPath();
        FileAllocationIntentStore store = new FileAllocationIntentStore(directory);
        AllocationIntent requested = new AllocationIntent("alloc-001", "order", 3,
                18L, "range-001", 100, "consumer-a",
                AllocationIntentStatus.REQUESTED);
        store.save(requested);

        FileAllocationIntentStore reloaded = new FileAllocationIntentStore(directory);
        assertEquals(1, reloaded.preload());
        assertEquals(1, reloaded.loadAll().size());
        assertEquals(requested, reloaded.load("alloc-001"));

        reloaded.save(requested.withStatus(AllocationIntentStatus.ALLOCATED));
        assertEquals(AllocationIntentStatus.ALLOCATED,
                reloaded.load("alloc-001").getStatus());
        assertNull(reloaded.load("missing"));
    }
}