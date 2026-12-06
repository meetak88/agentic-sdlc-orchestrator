package org.sdlcagents.agents.analysis;

import java.util.List;

/** Facts read from the Java sources; no model involved. */
public record CodebaseSummary(List<String> packages, List<Route> routes, List<String> entities, List<String> files) {

    public record Route(String method, String path, String file) {
    }
}
