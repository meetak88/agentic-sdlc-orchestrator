package org.sdlcagents.core.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Explicit dependency graph of SDLC stages. The order of execution is derived
 * from it; it is validated (unknown dependencies, cycles) on every change.
 */
public final class StageGraph {

    private final Map<String, StageDefinition> stages = new LinkedHashMap<>();
    private final Map<String, List<String>> deps = new LinkedHashMap<>();

    public synchronized StageGraph add(StageDefinition stage) {
        if (stages.containsKey(stage.name())) {
            throw new GraphException("duplicate stage " + stage.name());
        }
        stages.put(stage.name(), stage);
        deps.put(stage.name(), new ArrayList<>(stage.dependsOn()));
        return this;
    }

    /**
     * Runtime re-planning: splices {@code stage} after {@code after} and before {@code before}.
     * The change is undone if it would make the graph invalid. Inserting an existing stage is a no-op.
     */
    public synchronized void insert(StageDefinition stage, List<String> after, List<String> before) {
        if (stages.containsKey(stage.name())) {
            return;
        }
        Set<String> newDeps = new TreeSet<>(stage.dependsOn());
        newDeps.addAll(after);
        stages.put(stage.name(), stage);
        deps.put(stage.name(), new ArrayList<>(newDeps));
        List<String> touched = new ArrayList<>();
        for (String b : before) {
            if (!deps.containsKey(b)) {
                undoInsert(stage.name(), touched);
                throw new GraphException("cannot insert " + stage.name() + " before unknown stage " + b);
            }
            if (!deps.get(b).contains(stage.name())) {
                deps.get(b).add(stage.name());
                touched.add(b);
            }
        }
        try {
            validate();
        } catch (GraphException e) {
            undoInsert(stage.name(), touched);
            throw e;
        }
    }

    private void undoInsert(String name, List<String> touched) {
        stages.remove(name);
        deps.remove(name);
        for (String b : touched) {
            deps.get(b).remove(name);
        }
    }

    public synchronized List<String> validate() {
        for (Map.Entry<String, List<String>> e : deps.entrySet()) {
            for (String d : e.getValue()) {
                if (!stages.containsKey(d)) {
                    throw new GraphException(e.getKey() + " depends on unknown stage " + d);
                }
            }
        }
        return topoOrder();
    }

    /** Kahn's algorithm; ties broken alphabetically so the order is deterministic. */
    public synchronized List<String> topoOrder() {
        Map<String, Integer> indegree = new TreeMap<>();
        Map<String, List<String>> children = new TreeMap<>();
        for (String n : stages.keySet()) {
            indegree.put(n, deps.get(n).size());
            children.put(n, new ArrayList<>());
        }
        for (String n : stages.keySet()) {
            for (String d : deps.get(n)) {
                if (children.containsKey(d)) {
                    children.get(d).add(n);
                }
            }
        }
        Deque<String> queue = new ArrayDeque<>();
        for (Map.Entry<String, Integer> e : indegree.entrySet()) {
            if (e.getValue() == 0) {
                queue.add(e.getKey());
            }
        }
        List<String> order = new ArrayList<>();
        while (!queue.isEmpty()) {
            String n = queue.poll();
            order.add(n);
            List<String> kids = new ArrayList<>(children.get(n));
            Collections.sort(kids);
            for (String c : kids) {
                int left = indegree.get(c) - 1;
                indegree.put(c, left);
                if (left == 0) {
                    queue.add(c);
                }
            }
        }
        if (order.size() != stages.size()) {
            Set<String> stuck = new TreeSet<>(stages.keySet());
            stuck.removeAll(order);
            throw new GraphException("cycle detected among " + stuck);
        }
        return order;
    }

    /** Every stage that directly or transitively depends on {@code name}. */
    public synchronized Set<String> descendants(String name) {
        Set<String> out = new TreeSet<>();
        Deque<String> frontier = new ArrayDeque<>();
        frontier.push(name);
        while (!frontier.isEmpty()) {
            String cur = frontier.pop();
            for (Map.Entry<String, List<String>> e : deps.entrySet()) {
                if (e.getValue().contains(cur) && !out.contains(e.getKey())) {
                    out.add(e.getKey());
                    frontier.push(e.getKey());
                }
            }
        }
        return out;
    }

    /** Stages grouped by depth: the stages of one wave do not depend on each other. */
    public synchronized List<List<String>> waves() {
        Map<String, Integer> level = new LinkedHashMap<>();
        int max = -1;
        for (String n : topoOrder()) {
            int l = 0;
            for (String d : deps.get(n)) {
                l = Math.max(l, level.get(d) + 1);
            }
            level.put(n, l);
            max = Math.max(max, l);
        }
        List<List<String>> waves = new ArrayList<>();
        for (int i = 0; i <= max; i++) {
            waves.add(new ArrayList<>());
        }
        for (Map.Entry<String, Integer> e : level.entrySet()) {
            waves.get(e.getValue()).add(e.getKey());
        }
        for (List<String> w : waves) {
            Collections.sort(w);
        }
        return waves;
    }

    public synchronized StageDefinition stage(String name) {
        StageDefinition s = stages.get(name);
        if (s == null) {
            throw new GraphException("unknown stage " + name);
        }
        return s;
    }

    public synchronized boolean contains(String name) {
        return stages.containsKey(name);
    }

    public synchronized List<String> depsOf(String name) {
        if (!deps.containsKey(name)) {
            throw new GraphException("unknown stage " + name);
        }
        return List.copyOf(deps.get(name));
    }

    public synchronized List<String> names() {
        return List.copyOf(stages.keySet());
    }

    /** Live edges: stage -> its dependencies. */
    public synchronized Map<String, List<String>> edges() {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : deps.entrySet()) {
            copy.put(e.getKey(), List.copyOf(e.getValue()));
        }
        return copy;
    }

    public synchronized String toMermaid(Map<String, String> statuses) {
        StringBuilder sb = new StringBuilder("flowchart LR\n");
        for (String n : stages.keySet()) {
            String label = n;
            if (statuses != null && statuses.containsKey(n)) {
                label = n + "<br/>" + statuses.get(n);
            }
            sb.append("  ").append(n).append("[\"").append(label).append("\"]\n");
            for (String d : deps.get(n)) {
                sb.append("  ").append(d).append(" --> ").append(n).append('\n');
            }
        }
        return sb.toString();
    }
}
