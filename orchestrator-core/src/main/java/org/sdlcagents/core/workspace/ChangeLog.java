package org.sdlcagents.core.workspace;

import java.util.Map;
import java.util.TreeMap;

/** Cumulative diffs and changed-line counts of a run (feeds change-size policy and the release report). */
public final class ChangeLog {

    private final Map<String, String> diffs = new TreeMap<>();
    private final Map<String, Integer> changedLines = new TreeMap<>();

    public synchronized void add(String path, LineDiff.Result diff) {
        if (diffs.containsKey(path)) {
            diffs.put(path, diffs.get(path) + diff.text());
        } else {
            diffs.put(path, diff.text());
        }
        int before = 0;
        if (changedLines.containsKey(path)) {
            before = changedLines.get(path);
        }
        changedLines.put(path, before + diff.changedLines());
    }

    public synchronized Map<String, String> diffs() {
        return new TreeMap<>(diffs);
    }

    public synchronized Map<String, Integer> changedLines() {
        return new TreeMap<>(changedLines);
    }

    public synchronized void clear() {
        diffs.clear();
        changedLines.clear();
    }
}
