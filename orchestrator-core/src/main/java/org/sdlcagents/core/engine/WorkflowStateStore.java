package org.sdlcagents.core.engine;

import java.util.Optional;

public interface WorkflowStateStore {

    void save(WorkflowSnapshot snapshot);

    Optional<WorkflowSnapshot> load(String runId);
}
