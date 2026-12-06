package org.sdlcagents.core.engine;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Operator safe-stop. The supervisor checks it before scheduling each step;
 * stages already running finish, nothing new starts, state is persisted.
 */
public final class KillSwitch {

    private final Map<String, String> halted = new ConcurrentHashMap<>();

    public void halt(String runId, String reason) {
        halted.put(runId, reason);
    }

    public boolean isHalted(String runId) {
        return halted.containsKey(runId);
    }

    public String reason(String runId) {
        return halted.get(runId);
    }

    /** Re-arms a halted run so it can be resumed. */
    public void clear(String runId) {
        halted.remove(runId);
    }
}
