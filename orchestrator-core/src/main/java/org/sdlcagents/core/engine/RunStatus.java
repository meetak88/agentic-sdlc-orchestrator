package org.sdlcagents.core.engine;

public enum RunStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    /** Paused at a human checkpoint; resume after the decision. */
    AWAITING_APPROVAL,
    /** Stopped by the kill switch. */
    HALTED,
    /** Stopped for another reason (e.g. a blocked entry gate or a rejected re-plan). */
    SAFE_STOPPED
}
