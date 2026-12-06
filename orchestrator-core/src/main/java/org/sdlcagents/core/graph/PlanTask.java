package org.sdlcagents.core.graph;

import java.util.List;

/** A planned unit of implementation work: the files it touches and the tasks it must wait for. */
public record PlanTask(String id, String title, List<String> deps, List<String> files) {

    public PlanTask {
        deps = List.copyOf(deps);
        files = List.copyOf(files);
    }
}
