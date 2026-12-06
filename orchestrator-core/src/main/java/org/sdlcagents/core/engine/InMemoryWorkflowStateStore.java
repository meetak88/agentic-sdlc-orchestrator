package org.sdlcagents.core.engine;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public final class InMemoryWorkflowStateStore implements WorkflowStateStore {

    private final Map<String, WorkflowSnapshot> snapshots = new HashMap<>();
    private int saves;

    @Override
    public synchronized void save(WorkflowSnapshot snapshot) {
        snapshots.put(snapshot.runId(), snapshot);
        saves++;
    }

    @Override
    public synchronized Optional<WorkflowSnapshot> load(String runId) {
        return Optional.ofNullable(snapshots.get(runId));
    }

    public synchronized int saveCount() {
        return saves;
    }
}
