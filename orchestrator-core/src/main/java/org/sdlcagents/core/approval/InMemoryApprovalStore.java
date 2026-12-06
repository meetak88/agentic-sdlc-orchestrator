package org.sdlcagents.core.approval;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

public final class InMemoryApprovalStore implements ApprovalStore {

    private final Map<String, Map<String, ApprovalRecord>> decisions = new HashMap<>();
    private final Map<String, Map<String, PendingApproval>> pending = new HashMap<>();

    @Override
    public synchronized Optional<ApprovalRecord> decision(String runId, String checkpoint) {
        if (decisions.containsKey(runId) && decisions.get(runId).containsKey(checkpoint)) {
            return Optional.of(decisions.get(runId).get(checkpoint));
        }
        return Optional.empty();
    }

    @Override
    public synchronized void saveDecision(String runId, ApprovalRecord record) {
        if (!decisions.containsKey(runId)) {
            decisions.put(runId, new TreeMap<>());
        }
        decisions.get(runId).put(record.checkpoint(), record);
    }

    @Override
    public synchronized Map<String, PendingApproval> pending(String runId) {
        if (pending.containsKey(runId)) {
            return new TreeMap<>(pending.get(runId));
        }
        return Map.of();
    }

    @Override
    public synchronized void savePending(String runId, PendingApproval p) {
        if (!pending.containsKey(runId)) {
            pending.put(runId, new TreeMap<>());
        }
        pending.get(runId).put(p.checkpoint(), p);
    }

    @Override
    public synchronized void removePending(String runId, String checkpoint) {
        if (pending.containsKey(runId)) {
            pending.get(runId).remove(checkpoint);
        }
    }
}
