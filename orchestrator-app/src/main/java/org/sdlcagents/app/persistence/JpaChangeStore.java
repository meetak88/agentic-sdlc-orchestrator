package org.sdlcagents.app.persistence;

import java.util.List;

import org.sdlcagents.core.workspace.ChangeEntry;
import org.sdlcagents.core.workspace.ChangeStore;
import org.springframework.stereotype.Component;

@Component
public class JpaChangeStore implements ChangeStore {

    private final ChangeRepository repository;

    public JpaChangeStore(ChangeRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<ChangeEntry> entries(String runId) {
        return repository.findByRunIdOrderById(runId).stream().map(row -> row.toEntry()).toList();
    }

    @Override
    public void append(String runId, ChangeEntry entry) {
        repository.save(new ChangeRow(runId, entry));
    }

    @Override
    public void deleteStage(String runId, String stage) {
        repository.deleteByRunIdAndStage(runId, stage);
    }

    @Override
    public void clear(String runId) {
        repository.deleteByRunId(runId);
    }
}
