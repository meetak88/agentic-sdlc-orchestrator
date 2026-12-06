package org.sdlcagents.core.workspace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class InMemoryChangeStore implements ChangeStore {

    private final Map<String, List<ChangeEntry>> byRun = new HashMap<>();

    @Override
    public synchronized List<ChangeEntry> entries(String runId) {
        if (byRun.containsKey(runId)) {
            return List.copyOf(byRun.get(runId));
        }
        return List.of();
    }

    @Override
    public synchronized void append(String runId, ChangeEntry entry) {
        if (!byRun.containsKey(runId)) {
            byRun.put(runId, new ArrayList<>());
        }
        byRun.get(runId).add(entry);
    }

    @Override
    public synchronized void deleteStage(String runId, String stage) {
        if (byRun.containsKey(runId)) {
            byRun.get(runId).removeIf(e -> e.stage().equals(stage));
        }
    }

    @Override
    public synchronized void clear(String runId) {
        byRun.remove(runId);
    }
}
