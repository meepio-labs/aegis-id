package com.meepio.middleware.aegis.id.admin.incident;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 内存事件存储的基础契约测试。
 *
 * <p>重点验证 P0 证据不能被覆盖或静默丢弃：</p>
 * <ol>
 *   <li>eventId 与来源指纹都必须幂等；</li>
 *   <li>状态推进必须带 expected status；</li>
 *   <li>容量满时失败，而不是淘汰历史事件。</li>
 * </ol>
 */
public class InMemoryAdminIncidentStoreTest {

    private InMemoryAdminIncidentStore store;

    @Before
    public void setUp() {
        store = new InMemoryAdminIncidentStore(2);
    }

    @Test
    public void shouldInsertAndQueryByEventIdAndFingerprint() {
        AdminIncidentRecord record = record("event-001", "fingerprint-001", 100L);
        assertTrue(store.insert(record));
        assertFalse(store.insert(record));

        assertEquals(record, store.get("event-001"));
        assertEquals(record, store.getBySourceFingerprint("fingerprint-001"));
        assertNull(store.get("missing"));
        assertNull(store.getBySourceFingerprint("missing"));
    }

    @Test
    public void shouldRejectDuplicateSourceFingerprintEvenWithDifferentEventId() {
        assertTrue(store.insert(record("event-001", "fingerprint-001", 100L)));
        assertFalse(store.insert(record("event-002", "fingerprint-001", 101L)));

        assertNull(store.get("event-002"));
    }

    @Test
    public void shouldUpdateStatusWithCas() {
        AdminIncidentRecord record = record("event-001", "fingerprint-001", 100L);
        store.insert(record);

        assertTrue(store.updateStatus("event-001", AdminIncidentStatus.OPEN,
                AdminIncidentStatus.PROCESSING, 200L));
        assertFalse(store.updateStatus("event-001", AdminIncidentStatus.OPEN,
                AdminIncidentStatus.CLOSED, 300L));
        assertTrue(store.updateStatus("event-001", AdminIncidentStatus.PROCESSING,
                AdminIncidentStatus.CLOSED, 400L));

        assertEquals(AdminIncidentStatus.CLOSED, store.get("event-001").getStatus());
        assertEquals(400L, store.get("event-001").getUpdatedAtMillis());
    }

    @Test
    public void shouldAttachTicketWithoutChangingIncidentStatus() {
        AdminIncidentRecord record = record("event-001", "fingerprint-001", 100L);
        store.insert(record);

        assertTrue(store.attachTicket("event-001", "OPS-001", "https://ops/1",
                AdminIncidentTicketStatus.LINKED, null, 200L));

        AdminIncidentRecord updated = store.get("event-001");
        assertEquals(AdminIncidentStatus.OPEN, updated.getStatus());
        assertEquals("OPS-001", updated.getTicketId());
        assertEquals(AdminIncidentTicketStatus.LINKED, updated.getTicketStatus());
        assertFalse(store.attachTicket("missing", "OPS-001", null,
                AdminIncidentTicketStatus.LINKED, null, 300L));
    }

    @Test
    public void shouldListWithFiltersAndLimit() {
        store.insert(record("event-001", "fingerprint-001", 100L));
        store.insert(record("event-002", "fingerprint-002", 101L));

        List<AdminIncidentRecord> all = store.list(new AdminIncidentQuery(
                10, "order", 3, AdminIncidentStatus.OPEN, AdminIncidentSeverity.P0));
        assertEquals(2, all.size());

        List<AdminIncidentRecord> filtered = store.list(new AdminIncidentQuery(
                10, "payment", null, null, null));
        assertEquals(0, filtered.size());

        List<AdminIncidentRecord> limited = store.list(new AdminIncidentQuery(
                1, "order", null, null, null));
        assertEquals(1, limited.size());
    }

    @Test
    public void shouldFailWhenCapacityIsExhausted() {
        store.insert(record("event-001", "fingerprint-001", 100L));
        store.insert(record("event-002", "fingerprint-002", 101L));

        try {
            store.insert(record("event-003", "fingerprint-003", 102L));
            fail("in-memory incident store must not evict P0 evidence");
        } catch (IllegalStateException expected) {
            assertEquals(2, store.list(new AdminIncidentQuery(10,
                    null, null, null, null)).size());
        }
    }

    private static AdminIncidentRecord record(String eventId,
                                              String fingerprint,
                                              long timestamp) {
        return new AdminIncidentRecord(
                eventId,
                AdminIncidentService.SOURCE_RECONCILIATION,
                fingerprint,
                "order",
                3,
                AdminIncidentSeverity.P0,
                java.util.Collections.singletonList("REDIS_ALLOC_MISSING"),
                AdminIncidentStatus.OPEN,
                "CRITICAL reconciliation on order/3",
                "critical summary",
                AdminIncidentService.RECOMMEND_PROMOTE_DB_ONLY,
                "Redis execution state is suspect",
                null,
                null,
                AdminIncidentTicketStatus.NONE,
                null,
                timestamp,
                timestamp);
    }
}
