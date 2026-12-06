package org.sdlcagents.core.context;

import java.util.List;

/** A stage asks the orchestrator to splice an optional stage into the graph at runtime. */
public record StageInsertRequest(String name, List<String> after, List<String> before, String reason) {

    public StageInsertRequest {
        after = List.copyOf(after);
        before = List.copyOf(before);
    }
}
