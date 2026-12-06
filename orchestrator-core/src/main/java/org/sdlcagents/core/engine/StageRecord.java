package org.sdlcagents.core.engine;

/** What the engine knows about a stage execution; persisted so a resumed run can reuse it. */
public record StageRecord(StageStatus status, String fingerprint, String outputHash, int attempts, String error,
                          double seconds) {

    public StageRecord withStatus(StageStatus newStatus) {
        return new StageRecord(newStatus, fingerprint, outputHash, attempts, error, seconds);
    }
}
