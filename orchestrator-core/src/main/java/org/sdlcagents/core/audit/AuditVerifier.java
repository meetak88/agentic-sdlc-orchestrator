package org.sdlcagents.core.audit;

import java.util.List;

/** Recomputes every hash and link; reports the first event that was changed, removed or re-ordered. */
public final class AuditVerifier {

    private AuditVerifier() {
    }

    public static AuditVerification verify(List<AuditEvent> events) {
        String prev = AuditLog.GENESIS;
        long expectedSeq = 1;
        int count = 0;
        for (AuditEvent e : events) {
            count++;
            if (e.seq() != expectedSeq) {
                return new AuditVerification(false, count, e.seq(),
                        "sequence gap at seq " + e.seq() + " (expected " + expectedSeq + "): an event was removed or re-ordered");
            }
            if (!prev.equals(e.prevHash())) {
                return new AuditVerification(false, count, e.seq(), "chain broken at seq " + e.seq() + ": prev_hash mismatch");
            }
            if (!AuditLog.digest(e).equals(e.hash())) {
                return new AuditVerification(false, count, e.seq(), "event seq " + e.seq() + " was modified (hash mismatch)");
            }
            prev = e.hash();
            expectedSeq++;
        }
        return new AuditVerification(true, count, null, "audit chain intact (" + count + " events)");
    }
}
