package org.sdlcagents.core.workspace;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Diffs and changed-line counts of a run, read from the change journal so they survive a restart.
 * Feeds the change-size policy and the release report.
 */
public final class ChangeLog {

    private final String runId;
    private final ChangeStore store;

    ChangeLog(String runId, ChangeStore store) {
        this.runId = runId;
        this.store = store;
    }

    public Map<String, String> diffs() {
        Map<String, String> out = new TreeMap<>();
        for (ChangeEntry e : store.entries(runId)) {
            if (out.containsKey(e.path())) {
                out.put(e.path(), out.get(e.path()) + e.diff());
            } else {
                out.put(e.path(), e.diff());
            }
        }
        return out;
    }

    public Map<String, Integer> changedLines() {
        Map<String, Integer> out = new TreeMap<>();
        for (ChangeEntry e : store.entries(runId)) {
            int before = 0;
            if (out.containsKey(e.path())) {
                before = out.get(e.path());
            }
            out.put(e.path(), before + e.changedLines());
        }
        return out;
    }

    void add(ChangeEntry entry) {
        store.append(runId, entry);
    }

    List<ChangeEntry> entriesOf(String stage) {
        return store.entries(runId).stream().filter(e -> e.stage().equals(stage)).toList();
    }

    void forgetStage(String stage) {
        store.deleteStage(runId, stage);
    }

    void clear() {
        store.clear(runId);
    }
}
