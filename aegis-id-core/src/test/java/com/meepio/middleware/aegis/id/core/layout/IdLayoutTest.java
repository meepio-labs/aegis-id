package com.meepio.middleware.aegis.id.core.layout;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class IdLayoutTest {

    @Test
    public void shouldEncodeAndDecodeV1Layout() {
        IdLayout layout = IdLayout.V1_SLOT8_SEQ55;
        long id = layout.encode(255, 123456789L);

        assertEquals(255, layout.decodeSlot(id));
        assertEquals(123456789L, layout.decodeSequence(id));
    }

    @Test
    public void shouldKeepPositiveForMaxSlotId() {
        IdLayout layout = IdLayout.V1_SLOT8_SEQ55;
        long id = layout.encode(255, 0L);

        assertEquals(255, layout.decodeSlot(id));
        assertEquals(0L, layout.decodeSequence(id));
    }
}