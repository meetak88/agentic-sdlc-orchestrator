package org.sdlcagents.core.workspace;

import java.util.List;

/** Persistence of the change journal of a run. */
public interface ChangeStore {

    /** Entries in the order they were appended. */
    List<ChangeEntry> entries(String runId);

    void append(String runId, ChangeEntry entry);

    void deleteStage(String runId, String stage);

    void clear(String runId);
}
