package org.sdlcagents.core.audit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class InMemoryAuditStore implements AuditStore {

    private final Map<String, List<AuditEvent>> byRun = new HashMap<>();

    @Override
    public synchronized void append(AuditEvent event) {
        if (!byRun.containsKey(event.runId())) {
            byRun.put(event.runId(), new ArrayList<>());
        }
        byRun.get(event.runId()).add(event);
    }

    @Override
    public synchronized List<AuditEvent> events(String runId) {
        if (byRun.containsKey(runId)) {
            return List.copyOf(byRun.get(runId));
        }
        return List.of();
    }

    @Override
    public synchronized Optional<AuditEvent> last(String runId) {
        if (!byRun.containsKey(runId) || byRun.get(runId).isEmpty()) {
            return Optional.empty();
        }
        List<AuditEvent> events = byRun.get(runId);
        return Optional.of(events.get(events.size() - 1));
    }

    /** Test hook: simulates tampering with stored history. */
    public synchronized void replace(String runId, int index, AuditEvent event) {
        byRun.get(runId).set(index, event);
    }

    /** Test hook: simulates deleting a stored event. */
    public synchronized void remove(String runId, int index) {
        byRun.get(runId).remove(index);
    }
}
