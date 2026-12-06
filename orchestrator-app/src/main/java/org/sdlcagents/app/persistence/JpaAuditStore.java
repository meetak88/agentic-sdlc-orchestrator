package org.sdlcagents.app.persistence;

import java.util.List;
import java.util.Optional;

import org.sdlcagents.core.audit.AuditEvent;
import org.sdlcagents.core.audit.AuditStore;
import org.springframework.stereotype.Component;

@Component
public class JpaAuditStore implements AuditStore {

    private final AuditRepository repository;

    public JpaAuditStore(AuditRepository repository) {
        this.repository = repository;
    }

    @Override
    public void append(AuditEvent event) {
        repository.save(new AuditEntity(event));
    }

    @Override
    public List<AuditEvent> events(String runId) {
        return repository.findByRunIdOrderBySeq(runId).stream().map(row -> row.toEvent()).toList();
    }

    @Override
    public Optional<AuditEvent> last(String runId) {
        return repository.findFirstByRunIdOrderBySeqDesc(runId).map(row -> row.toEvent());
    }
}
