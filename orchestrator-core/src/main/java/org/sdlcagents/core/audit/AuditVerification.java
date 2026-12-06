package org.sdlcagents.core.audit;

/** Result of walking a chain: {@code brokenAtSeq} is null when the chain is intact. */
public record AuditVerification(boolean valid, int events, Long brokenAtSeq, String message) {
}
