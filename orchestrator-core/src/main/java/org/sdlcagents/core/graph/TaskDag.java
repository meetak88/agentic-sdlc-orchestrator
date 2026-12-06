package org.sdlcagents.core.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Validates a task plan and groups it into parallel waves. Tasks that touch the
 * same file and are not already ordered get an implicit edge (earlier task first),
 * so tasks in one wave never write the same file concurrently.
 */
public final class TaskDag {

    private TaskDag() {
    }

    public static TaskSchedule schedule(List<PlanTask> tasks) {
        Map<String, List<String>> deps = new LinkedHashMap<>();
        for (PlanTask t : tasks) {
            if (deps.containsKey(t.id())) {
                throw new GraphException("duplicate task " + t.id());
            }
            deps.put(t.id(), new ArrayList<>(t.deps()));
        }
        for (PlanTask t : tasks) {
            for (String d : t.deps()) {
                if (!deps.containsKey(d)) {
                    throw new GraphException("task " + t.id() + " depends on unknown task " + d);
                }
            }
        }
        List<ImplicitDependency> implicit = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            for (int j = i + 1; j < tasks.size(); j++) {
                PlanTask a = tasks.get(i);
                PlanTask b = tasks.get(j);
                Set<String> shared = new TreeSet<>(a.files());
                shared.retainAll(new HashSet<>(b.files()));
                if (!shared.isEmpty() && !reaches(deps, b.id(), a.id()) && !reaches(deps, a.id(), b.id())) {
                    deps.get(b.id()).add(a.id());
                    implicit.add(new ImplicitDependency(b.id(), a.id(), new ArrayList<>(shared)));
                }
            }
        }
        StageGraph g = new StageGraph();
        List<PlanTask> effective = new ArrayList<>();
        for (PlanTask t : tasks) {
            List<String> d = deps.get(t.id());
            g.add(StageDefinition.builder(t.id(), ctx -> Map.of()).dependsOn(d.toArray(new String[0])).build());
            effective.add(new PlanTask(t.id(), t.title(), d, t.files()));
        }
        return new TaskSchedule(effective, implicit, g.waves());
    }

    private static boolean reaches(Map<String, List<String>> deps, String src, String dst) {
        Deque<String> stack = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        stack.push(src);
        while (!stack.isEmpty()) {
            String cur = stack.pop();
            if (cur.equals(dst)) {
                return true;
            }
            if (seen.add(cur)) {
                for (String d : deps.get(cur)) {
                    stack.push(d);
                }
            }
        }
        return false;
    }
}
