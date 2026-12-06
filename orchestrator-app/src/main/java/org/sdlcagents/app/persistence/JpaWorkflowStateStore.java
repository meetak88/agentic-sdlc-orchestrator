package org.sdlcagents.app.persistence;

import java.util.Optional;

import org.sdlcagents.core.engine.WorkflowSnapshot;
import org.sdlcagents.core.engine.WorkflowStateStore;
import org.sdlcagents.core.json.CanonicalJson;
import org.springframework.stereotype.Component;

@Component
public class JpaWorkflowStateStore implements WorkflowStateStore {

    private final SnapshotRepository repository;

    public JpaWorkflowStateStore(SnapshotRepository repository) {
        this.repository = repository;
    }

    @Override
    public void save(WorkflowSnapshot snapshot) {
        repository.save(new SnapshotEntity(snapshot.runId(), CanonicalJson.write(snapshot)));
    }

    @Override
    public Optional<WorkflowSnapshot> load(String runId) {
        return repository.findById(runId)
                .map(row -> CanonicalJson.mapper().readValue(row.json(), WorkflowSnapshot.class));
    }
}
