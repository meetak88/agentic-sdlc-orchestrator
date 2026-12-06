package org.sdlcagents.core.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Governance 1: an explicit, validated dependency graph. */
class StageGraphTest {

    private static StageDefinition stage(String name, String... deps) {
        return StageDefinition.builder(name, ctx -> Map.of()).dependsOn(deps).build();
    }

    private static StageGraph sdlc() {
        return new StageGraph()
                .add(stage("intake"))
                .add(stage("requirements", "intake"))
                .add(stage("codebase_analysis"))
                .add(stage("design", "requirements", "codebase_analysis"))
                .add(stage("plan", "design"))
                .add(stage("implement", "plan"))
                .add(stage("tests", "implement"))
                .add(stage("security_review", "implement"))
                .add(stage("docs", "implement"))
                .add(stage("release_readiness", "tests", "security_review", "docs"));
    }

    @Test
    void topologicalOrderRespectsEveryDependency() {
        StageGraph g = sdlc();
        List<String> order = g.validate();
        for (String name : g.names()) {
            for (String d : g.depsOf(name)) {
                assertTrue(order.indexOf(d) < order.indexOf(name), d + " must come before " + name);
            }
        }
        assertEquals(order, g.topoOrder(), "order is deterministic");
    }

    @Test
    void wavesExposeParallelPathsAndJoins() {
        List<List<String>> waves = sdlc().waves();
        assertEquals(List.of("codebase_analysis", "intake"), waves.get(0));
        assertTrue(waves.contains(List.of("docs", "security_review", "tests")));
        assertEquals(List.of("release_readiness"), waves.get(waves.size() - 1));
    }

    @Test
    void rejectsUnknownDependencyDuplicateAndCycle() {
        assertThrows(GraphException.class, () -> new StageGraph().add(stage("a", "missing")).validate());
        assertThrows(GraphException.class, () -> new StageGraph().add(stage("a")).add(stage("a")));
        StageGraph cyclic = new StageGraph().add(stage("a", "b")).add(stage("b", "a"));
        GraphException e = assertThrows(GraphException.class, () -> cyclic.validate());
        assertTrue(e.getMessage().contains("cycle"));
    }

    @Test
    void descendantsAreTransitive() {
        assertEquals(Set.of("implement", "tests", "security_review", "docs", "release_readiness"),
                sdlc().descendants("plan"));
    }

    @Test
    void runtimeInsertSplicesStageBetweenNeighbours() {
        StageGraph g = sdlc();
        g.insert(stage("threat_model"), List.of("plan"), List.of("implement"));
        assertEquals(List.of("plan"), g.depsOf("threat_model"));
        assertTrue(g.depsOf("implement").contains("threat_model"));
        g.validate();
    }

    @Test
    void invalidInsertIsUndone() {
        StageGraph g = sdlc();
        assertThrows(GraphException.class,
                () -> g.insert(stage("loop"), List.of("release_readiness"), List.of("intake")));
        assertFalse(g.contains("loop"));
        assertFalse(g.depsOf("intake").contains("loop"));
        g.validate();
    }

    @Test
    void mermaidListsEveryEdge() {
        String m = sdlc().toMermaid(Map.of("design", "SUCCEEDED"));
        assertTrue(m.contains("requirements --> design"));
        assertTrue(m.contains("codebase_analysis --> design"));
        assertTrue(m.contains("design<br/>SUCCEEDED"));
    }
}
