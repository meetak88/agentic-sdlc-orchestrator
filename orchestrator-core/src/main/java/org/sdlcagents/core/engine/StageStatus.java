package org.sdlcagents.core.engine;

public enum StageStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    SKIPPED,
    FAILED,
    /** An entry gate did not pass. */
    BLOCKED,
    AWAITING_APPROVAL,
    /** Succeeded earlier, but the code it was built on was rolled back. */
    ROLLED_BACK;

    /** Dependants may start once all their dependencies are done. */
    public boolean isDone() {
        return this == SUCCEEDED || this == SKIPPED;
    }
}
