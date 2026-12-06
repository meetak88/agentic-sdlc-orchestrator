package org.sdlcagents.core.graph;

import java.util.List;

/** Validated plan: tasks with their effective deps, the implicit edges added, and parallel waves. */
public record TaskSchedule(List<PlanTask> tasks, List<ImplicitDependency> implicitDependencies,
                           List<List<String>> waves) {

    public TaskSchedule {
        tasks = List.copyOf(tasks);
        implicitDependencies = List.copyOf(implicitDependencies);
        waves = List.copyOf(waves);
    }
}
