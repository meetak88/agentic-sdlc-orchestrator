package org.sdlcagents.core.audit;

/**
 * One append-only audit entry. {@code dataJson} is canonical JSON so the hash can be
 * recomputed byte-for-byte after a round trip through any store.
 */
public record AuditEvent(
        long seq,
        String timestamp,
        String runId,
        String type,
        String stage,
        String actor,
        String dataJson,
        String prevHash,
        String hash) {
}
