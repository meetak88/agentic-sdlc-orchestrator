package org.sdlcagents.core.approval;

/** A checkpoint that is waiting for a human; the run is safe-stopped until it is decided. */
public record PendingApproval(String checkpoint, String stage, String evidenceHash, String summary) {
}
