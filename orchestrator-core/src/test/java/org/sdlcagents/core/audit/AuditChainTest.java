package org.sdlcagents.core.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Governance 7: append-only, SHA-256 hash-chained audit log with verification. */
class AuditChainTest {

    private static InMemoryAuditStore seeded() {
        InMemoryAuditStore store = new InMemoryAuditStore();
        AuditLog log = new AuditLog("r1", store);
        log.record("run_started", null, Map.of("scenario", "greenfield"));
        log.record("stage_started", "design", Map.of("fingerprint", "abc"));
        log.record("approval", "plan", "tech-lead", Map.of("decision", "APPROVED"));
        log.record("run_finished", null, Map.of("status", "COMPLETED"));
        return store;
    }

    @Test
    void eachEventLinksToThePreviousOne() {
        List<AuditEvent> events = seeded().events("r1");
        assertEquals(AuditLog.GENESIS, events.get(0).prevHash());
        for (int i = 1; i < events.size(); i++) {
            assertEquals(events.get(i - 1).hash(), events.get(i).prevHash());
            assertEquals(64, events.get(i).hash().length());
        }
        AuditVerification v = AuditVerifier.verify(events);
        assertTrue(v.valid());
        assertEquals(4, v.events());
    }

    @Test
    void modifiedEventIsDetected() {
        InMemoryAuditStore store = seeded();
        AuditEvent original = store.events("r1").get(2);
        AuditEvent forged = new AuditEvent(original.seq(), original.timestamp(), original.runId(), original.type(),
                original.stage(), "someone-else", original.dataJson(), original.prevHash(), original.hash());
        store.replace("r1", 2, forged);

        AuditVerification v = AuditVerifier.verify(store.events("r1"));
        assertFalse(v.valid());
        assertEquals(3L, v.brokenAtSeq());
        assertTrue(v.message().contains("modified"));
    }

    @Test
    void rehashedForgeryBreaksTheNextLink() {
        InMemoryAuditStore store = seeded();
        AuditEvent o = store.events("r1").get(1);
        String data = "{\"fingerprint\":\"zzz\"}";
        String hash = AuditLog.digest(o.seq(), o.timestamp(), o.runId(), o.type(), o.stage(), o.actor(), data, o.prevHash());
        store.replace("r1", 1, new AuditEvent(o.seq(), o.timestamp(), o.runId(), o.type(), o.stage(), o.actor(), data,
                o.prevHash(), hash));

        AuditVerification v = AuditVerifier.verify(store.events("r1"));
        assertFalse(v.valid());
        assertEquals(3L, v.brokenAtSeq());
    }

    @Test
    void deletedEventIsDetected() {
        InMemoryAuditStore store = seeded();
        store.remove("r1", 1);
        AuditVerification v = AuditVerifier.verify(store.events("r1"));
        assertFalse(v.valid());
        assertEquals(3L, v.brokenAtSeq());
    }

    @Test
    void resumedLogContinuesTheChain() {
        InMemoryAuditStore store = seeded();
        AuditLog resumed = new AuditLog("r1", store);
        AuditEvent next = resumed.record("run_resumed", null, Map.of());
        assertEquals(5, next.seq());
        assertTrue(AuditVerifier.verify(store.events("r1")).valid());
    }
}
