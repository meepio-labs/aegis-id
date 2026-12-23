package com.meepio.middleware.aegis.id.core.intent;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class FileRangeAuthorizationIntentStoreTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void shouldPersistAndReloadRangeIntentAcrossStoreInstances() throws Exception {
        Path directory = temporaryFolder.newFolder("range-intents").toPath();
        FileRangeAuthorizationIntentStore store =
                new FileRangeAuthorizationIntentStore(directory);
        RangeAuthorizationIntent requested = new RangeAuthorizationIntent(
                "range-001", "order", 3, 1000L, "owner", "fp-001",
                RangeAuthorizationIntentStatus.REQUESTED);
        store.save(requested);

        FileRangeAuthorizationIntentStore reloaded =
                new FileRangeAuthorizationIntentStore(directory);
        assertEquals(1, reloaded.preload());
        assertEquals(1, reloaded.loadAll().size());
        assertEquals(requested, reloaded.load("range-001"));

        reloaded.save(requested.withStatus(RangeAuthorizationIntentStatus.GRANTED));
        assertEquals(RangeAuthorizationIntentStatus.GRANTED,
                reloaded.load("range-001").getStatus());
        assertNull(reloaded.load("missing"));
    }
}
