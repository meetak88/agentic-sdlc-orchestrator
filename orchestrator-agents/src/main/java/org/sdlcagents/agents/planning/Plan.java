package org.sdlcagents.agents.planning;

import java.util.List;
import java.util.Map;

import org.sdlcagents.core.graph.PlanTask;
import org.sdlcagents.core.json.CanonicalJson;

/**
 * The planner's structured output.
 *
 * @param protectedPaths  every file in the tasks that policy protects (workspace-relative)
 * @param newDependencies every dependency to be added, as {@code groupId:artifactId}
 */
public record Plan(String summary, List<PlanTask> tasks, List<String> protectedPaths, List<String> newDependencies) {

    public Plan {
        summary = summary == null ? "" : summary;
        tasks = tasks == null ? List.of() : List.copyOf(tasks);
        protectedPaths = protectedPaths == null ? List.of() : List.copyOf(protectedPaths);
        newDependencies = newDependencies == null ? List.of() : List.copyOf(newDependencies);
    }

    /** Reads a plan back from the stage output stored in the workflow context. */
    public static Plan from(Map<String, Object> output) {
        return CanonicalJson.mapper().convertValue(output, Plan.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> toOutput() {
        return CanonicalJson.mapper().convertValue(this, Map.class);
    }
}
