package org.sdlcagents.core.graph;

import java.util.List;

/** An ordering edge the orchestrator added because two tasks write the same file. */
public record ImplicitDependency(String task, String waitsFor, List<String> sharedFiles) {

    public ImplicitDependency {
        sharedFiles = List.copyOf(sharedFiles);
    }
}
